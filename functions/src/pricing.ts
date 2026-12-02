/**
 * Server-side copy of the app's pricing rules (MemberTier, Vouchers.kt, Points.kt).
 * The app calculates the bill on the phone; before anyone pays, the server
 * re-checks every number so a modified app can't make its own prices.
 * Keep these in sync with the Kotlin code.
 */

export const TIER_DISCOUNT_PERCENT: Record<string, number> = {
  NONE: 0,
  SILVER: 5,
  GOLD: 10,
};

const POINTS_REDEEM_BLOCK = 10;
const POINTS_BLOCK_VALUE = 5_000;

export interface Line {
  itemId: string;
  price: number;
  qty: number;
}

export interface VoucherTerms {
  type: string;
  value: number;
  maxDiscount: number;
  minSpend: number;
}

export interface OrderNumbers {
  lines: Line[];
  subtotal: number;
  memberTier: string;
  discount: number;
  voucherDiscount: number;
  pointsRedeemed: number;
  pointsDiscount: number;
  total: number;
}

/** Mirrors Vouchers.discount in Vouchers.kt. */
export function voucherDiscount(v: VoucherTerms, amount: number): number {
  if (amount <= 0 || amount < v.minSpend) return 0;
  const raw = v.type === "percent" ? Math.floor((amount * v.value) / 100) : v.value;
  const capped = v.maxDiscount > 0 ? Math.min(raw, v.maxDiscount) : raw;
  return Math.max(0, Math.min(capped, amount));
}

/** Mirrors Points.value in Points.kt. */
export function pointsValue(points: number): number {
  return Math.floor(points / POINTS_REDEEM_BLOCK) * POINTS_BLOCK_VALUE;
}

/**
 * Re-does the bill from trusted inputs and lists every number that doesn't match.
 * [menuPrices] are today's prices from the menu; [voucher] is the voucher the
 * order says it used (already checked to belong to this order), or null.
 */
export function checkTotals(
  order: OrderNumbers,
  menuPrices: Map<string, number>,
  voucher: VoucherTerms | null,
): string[] {
  const problems: string[] = [];

  for (const line of order.lines) {
    const price = menuPrices.get(line.itemId);
    if (price === undefined) problems.push(`item ${line.itemId} is not on the menu`);
    else if (price !== line.price) problems.push(`item ${line.itemId} costs ${price}, order says ${line.price}`);
    if (!Number.isInteger(line.qty) || line.qty <= 0) problems.push(`item ${line.itemId} has quantity ${line.qty}`);
  }

  const subtotal = order.lines.reduce((sum, l) => sum + l.price * l.qty, 0);
  if (subtotal !== order.subtotal) problems.push(`subtotal should be ${subtotal}, order says ${order.subtotal}`);

  const percent = TIER_DISCOUNT_PERCENT[order.memberTier];
  if (percent === undefined) problems.push(`unknown member tier ${order.memberTier}`);
  const discount = Math.floor((subtotal * (percent ?? 0)) / 100);
  if (discount !== order.discount) problems.push(`member discount should be ${discount}, order says ${order.discount}`);

  const vDiscount = voucher ? voucherDiscount(voucher, subtotal - discount) : 0;
  if (vDiscount !== order.voucherDiscount) {
    problems.push(`voucher discount should be ${vDiscount}, order says ${order.voucherDiscount}`);
  }

  const pDiscount = pointsValue(order.pointsRedeemed);
  if (pDiscount !== order.pointsDiscount) {
    problems.push(`points discount should be ${pDiscount}, order says ${order.pointsDiscount}`);
  }
  if (pDiscount > subtotal - discount - vDiscount) problems.push("points discount is more than the bill");

  const total = subtotal - discount - vDiscount - pDiscount;
  if (total !== order.total) problems.push(`total should be ${total}, order says ${order.total}`);

  return problems;
}
