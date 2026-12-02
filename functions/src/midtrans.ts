import { createHash, timingSafeEqual } from "node:crypto";

/**
 * Midtrans Snap: a hosted payment page with QRIS, GoPay, ShopeePay, bank transfer
 * (virtual account) and cards. Docs: https://docs.midtrans.com/reference/snap-api
 */

export type PaymentStatus = "paid" | "pending" | "failed";

export interface SnapTransaction {
  token: string;
  redirect_url: string;
}

function snapUrl(production: boolean): string {
  return production
    ? "https://app.midtrans.com/snap/v1/transactions"
    : "https://app.sandbox.midtrans.com/snap/v1/transactions";
}

export async function createSnapTransaction(
  serverKey: string,
  production: boolean,
  body: {
    orderId: string;
    amount: number;
    itemName: string;
    customerPhone?: string;
    expiryMinutes: number;
  },
): Promise<SnapTransaction> {
  const response = await fetch(snapUrl(production), {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Accept: "application/json",
      Authorization: "Basic " + Buffer.from(serverKey + ":").toString("base64"),
    },
    body: JSON.stringify({
      transaction_details: { order_id: body.orderId, gross_amount: body.amount },
      // One line for the whole bill, so it always adds up to gross_amount after discounts.
      item_details: [{ id: "bill", price: body.amount, quantity: 1, name: body.itemName.slice(0, 50) }],
      customer_details: body.customerPhone ? { phone: body.customerPhone } : undefined,
      expiry: { unit: "minutes", duration: body.expiryMinutes },
    }),
  });
  if (!response.ok) {
    throw new Error(`Midtrans responded ${response.status}: ${await response.text()}`);
  }
  return (await response.json()) as SnapTransaction;
}

/**
 * Midtrans signs each notification with SHA512(order_id + status_code + gross_amount + server key).
 * Anything that fails this check did not come from Midtrans.
 */
export function isValidSignature(
  n: { order_id?: string; status_code?: string; gross_amount?: string; signature_key?: string },
  serverKey: string,
): boolean {
  if (!n.order_id || !n.status_code || !n.gross_amount || !n.signature_key) return false;
  const expected = createHash("sha512")
    .update(n.order_id + n.status_code + n.gross_amount + serverKey)
    .digest("hex");
  const a = Buffer.from(expected);
  const b = Buffer.from(n.signature_key);
  return a.length === b.length && timingSafeEqual(a, b);
}

/** Maps Midtrans transaction_status (+ fraud_status for cards) to our three states; null = ignore. */
export function mapStatus(transactionStatus?: string, fraudStatus?: string): PaymentStatus | null {
  switch (transactionStatus) {
    case "settlement":
      return "paid";
    case "capture":
      return fraudStatus === "accept" || fraudStatus === undefined ? "paid" : "pending";
    case "pending":
      return "pending";
    case "deny":
    case "cancel":
    case "expire":
    case "failure":
      return "failed";
    default:
      return null; // refund, chargeback, authorize: handle in the Midtrans dashboard for now
  }
}
