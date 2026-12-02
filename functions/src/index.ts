import { initializeApp } from "firebase-admin/app";
import { FieldValue, getFirestore, Timestamp } from "firebase-admin/firestore";
import { logger } from "firebase-functions";
import { defineSecret } from "firebase-functions/params";
import { HttpsError, onCall, onRequest } from "firebase-functions/v2/https";
import { createSnapTransaction, isValidSignature, mapStatus } from "./midtrans";
import { checkTotals, Line, VoucherTerms } from "./pricing";

initializeApp();
const db = getFirestore();

const MIDTRANS_SERVER_KEY = defineSecret("MIDTRANS_SERVER_KEY");
const production = () => process.env.MIDTRANS_ENV === "production";

/** Jakarta, close to the guests. The app must call the same region (PaymentRepository.REGION). */
const REGION = "asia-southeast2";
const PAYMENT_EXPIRY_MINUTES = 30;

/**
 * Called by the app when a guest taps "Pay now". Checks the order really belongs to
 * them and that its total is right, then returns a Midtrans payment page URL.
 *
 * payments/{providerOrderId} remembers which order each Midtrans transaction pays,
 * because a guest may need several attempts (an expired QR code, a cancelled card).
 */
export const createPayment = onCall(
  { region: REGION, secrets: [MIDTRANS_SERVER_KEY] },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Please sign in again.");
    const { restaurantId, orderId } = request.data ?? {};
    if (typeof restaurantId !== "string" || typeof orderId !== "string") {
      throw new HttpsError("invalid-argument", "Missing order.");
    }

    const orderRef = db.doc(`restaurants/${restaurantId}/orders/${orderId}`);
    const snap = await orderRef.get();
    const order = snap.data();
    if (!order) throw new HttpsError("not-found", "Order not found.");
    if (order.uid !== uid) throw new HttpsError("permission-denied", "This isn't your order.");
    if (order.paymentStatus === "paid") return { paid: true };

    // Reuse a payment page that is still open, so the guest doesn't get two QR codes.
    const existing = order.payment;
    if (
      existing?.redirectUrl &&
      existing.createdAt instanceof Timestamp &&
      Date.now() - existing.createdAt.toMillis() < (PAYMENT_EXPIRY_MINUTES - 5) * 60_000
    ) {
      return { redirectUrl: existing.redirectUrl };
    }

    const problems = await verifyOrder(restaurantId, orderId, order);
    if (problems.length > 0) {
      logger.warn("Order total failed verification", { restaurantId, orderId, problems });
      throw new HttpsError(
        "failed-precondition",
        "We couldn't confirm this order's total. Please pay at the cashier.",
      );
    }

    const total: number = order.total;
    if (total <= 0) {
      // Fully covered by vouchers and points: nothing to charge.
      await orderRef.update({ paymentStatus: "paid", paymentMethod: "voucher", paidAt: FieldValue.serverTimestamp() });
      return { paid: true };
    }

    const providerOrderId = `RQ-${orderId}-${Date.now().toString(36)}`;
    const user = (await db.doc(`users/${uid}`).get()).data();
    const restaurant = (await db.doc(`restaurants/${restaurantId}`).get()).data();
    const transaction = await createSnapTransaction(MIDTRANS_SERVER_KEY.value(), production(), {
      orderId: providerOrderId,
      amount: total,
      itemName: `${restaurant?.name ?? "RestoQR"} order`,
      customerPhone: user?.phoneNumber ?? undefined,
      expiryMinutes: PAYMENT_EXPIRY_MINUTES,
    });

    const now = Timestamp.now();
    await db.doc(`payments/${providerOrderId}`).set({
      restaurantId,
      orderId,
      uid,
      amount: total,
      status: "created",
      createdAt: now,
    });
    await orderRef.update({
      payment: { provider: "midtrans", providerOrderId, redirectUrl: transaction.redirect_url, createdAt: now },
    });
    return { redirectUrl: transaction.redirect_url };
  },
);

/**
 * Midtrans calls this when a payment changes state. Set it as the Payment
 * Notification URL in the Midtrans dashboard (Settings > Configuration).
 */
export const midtransNotification = onRequest(
  { region: REGION, secrets: [MIDTRANS_SERVER_KEY] },
  async (req, res) => {
    const n = req.body ?? {};
    if (!isValidSignature(n, MIDTRANS_SERVER_KEY.value())) {
      logger.warn("Rejected notification with a bad signature", { orderId: n.order_id });
      res.status(403).send("bad signature");
      return;
    }

    const paymentRef = db.doc(`payments/${n.order_id}`);
    const status = mapStatus(n.transaction_status, n.fraud_status);

    await db.runTransaction(async (tx) => {
      const payment = (await tx.get(paymentRef)).data();
      if (!payment) {
        logger.warn("Notification for an unknown payment", { orderId: n.order_id });
        return;
      }
      if (Math.round(Number(n.gross_amount)) !== payment.amount) {
        logger.error("Paid amount doesn't match the bill", { orderId: n.order_id, gross: n.gross_amount });
        return;
      }
      const orderRef = db.doc(`restaurants/${payment.restaurantId}/orders/${payment.orderId}`);
      const order = (await tx.get(orderRef)).data();

      tx.update(paymentRef, {
        status: status ?? n.transaction_status,
        paymentType: n.payment_type ?? null,
        updatedAt: FieldValue.serverTimestamp(),
      });

      // Never undo a payment, and ignore old attempts once a newer one exists.
      if (!order || order.paymentStatus === "paid" || status === null) return;
      if (status === "paid") {
        tx.update(orderRef, {
          paymentStatus: "paid",
          paymentMethod: n.payment_type ?? "online",
          paidAt: FieldValue.serverTimestamp(),
        });
      } else if (order.payment?.providerOrderId === n.order_id) {
        tx.update(orderRef, {
          paymentStatus: status === "pending" ? "pending" : "unpaid",
          // A failed or expired attempt can't be reused; the next "Pay now" makes a new one.
          ...(status === "failed" ? { payment: FieldValue.delete() } : {}),
        });
      }
    });

    res.status(200).send("ok");
  },
);

/** Gathers trusted data (menu prices, voucher, points history) and checks the order's numbers. */
async function verifyOrder(restaurantId: string, orderId: string, order: FirebaseFirestore.DocumentData) {
  const lines: Line[] = (order.items ?? []).map((l: any) => ({
    itemId: String(l.itemId),
    price: Number(l.price),
    qty: Number(l.qty),
  }));
  const problems: string[] = [];
  if (lines.length === 0) problems.push("order has no items");

  const menuDocs = lines.length
    ? await db.getAll(...lines.map((l) => db.doc(`restaurants/${restaurantId}/menu/${l.itemId}`)))
    : [];
  const prices = new Map<string, number>();
  for (const doc of menuDocs) if (doc.exists) prices.set(doc.id, Number(doc.get("price")));

  // The member tier must have been active when the order was placed.
  const tier: string = order.memberTier ?? "NONE";
  if (tier !== "NONE") {
    const user = (await db.doc(`users/${order.uid}`).get()).data();
    const until: Timestamp | undefined = user?.memberUntil;
    const placedAt: Timestamp | undefined = order.createdAt;
    if (user?.memberTier !== tier || !until || !placedAt || until.toMillis() < placedAt.toMillis()) {
      problems.push(`member tier ${tier} was not active`);
    }
  }

  let voucher: VoucherTerms | null = null;
  if (order.voucherId) {
    const v = (await db.doc(`users/${order.uid}/vouchers/${order.voucherId}`).get()).data();
    if (!v || v.usedOrderId !== orderId) problems.push(`voucher ${order.voucherId} was not used on this order`);
    else voucher = { type: v.type, value: v.value, maxDiscount: v.maxDiscount ?? 0, minSpend: v.minSpend ?? 0 };
  }

  const pointsRedeemed = Number(order.pointsRedeemed ?? 0);
  if (pointsRedeemed > 0) {
    // Spending points always leaves a history entry in the same transaction as the order.
    const history = await db.collection(`users/${order.uid}/points`).where("orderId", "==", orderId).get();
    const spent = -history.docs.reduce((sum, d) => sum + Math.min(0, Number(d.get("delta"))), 0);
    if (spent !== pointsRedeemed) problems.push(`order says ${pointsRedeemed} points used, history says ${spent}`);
  }

  return problems.concat(
    checkTotals(
      {
        lines,
        subtotal: Number(order.subtotal),
        memberTier: tier,
        discount: Number(order.discount ?? 0),
        voucherDiscount: Number(order.voucherDiscount ?? 0),
        pointsRedeemed,
        pointsDiscount: Number(order.pointsDiscount ?? 0),
        total: Number(order.total),
      },
      prices,
      voucher,
    ),
  );
}
