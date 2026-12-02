import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { test } from "node:test";
import { isValidSignature, mapStatus } from "./midtrans";
import { checkTotals, OrderNumbers, voucherDiscount } from "./pricing";

const prices = new Map([
  ["nasi", 25_000],
  ["teh", 8_000],
]);

function order(overrides: Partial<OrderNumbers> = {}): OrderNumbers {
  // 2 nasi + 1 teh = 58.000; Silver 5% = 2.900
  return {
    lines: [
      { itemId: "nasi", price: 25_000, qty: 2 },
      { itemId: "teh", price: 8_000, qty: 1 },
    ],
    subtotal: 58_000,
    memberTier: "SILVER",
    discount: 2_900,
    voucherDiscount: 0,
    pointsRedeemed: 0,
    pointsDiscount: 0,
    total: 55_100,
    ...overrides,
  };
}

test("a correct order passes", () => {
  assert.deepEqual(checkTotals(order(), prices, null), []);
});

test("a cheaper price than the menu is caught", () => {
  const lines = [
    { itemId: "nasi", price: 1_000, qty: 2 },
    { itemId: "teh", price: 8_000, qty: 1 },
  ];
  assert.notDeepEqual(checkTotals(order({ lines, subtotal: 10_000 }), prices, null), []);
});

test("a made-up total is caught", () => {
  assert.notDeepEqual(checkTotals(order({ total: 1_000 }), prices, null), []);
});

test("voucher and points are applied in the app's order", () => {
  const welcome = { type: "amount", value: 10_000, maxDiscount: 0, minSpend: 30_000 };
  // 58.000 - 2.900 - 10.000 voucher - 10.000 (20 points) = 35.100
  const o = order({ voucherDiscount: 10_000, pointsRedeemed: 20, pointsDiscount: 10_000, total: 35_100 });
  assert.deepEqual(checkTotals(o, prices, welcome), []);
});

test("voucher discount matches the Kotlin rules", () => {
  const birthday = { type: "percent", value: 20, maxDiscount: 50_000, minSpend: 0 };
  assert.equal(voucherDiscount(birthday, 100_000), 20_000);
  assert.equal(voucherDiscount(birthday, 400_000), 50_000);
  assert.equal(voucherDiscount({ type: "amount", value: 10_000, maxDiscount: 0, minSpend: 30_000 }, 29_999), 0);
});

test("notification signatures are checked", () => {
  const key = "SB-Mid-server-test";
  const n = { order_id: "RQ-abc-1", status_code: "200", gross_amount: "55100.00" };
  const signature_key = createHash("sha512").update(n.order_id + n.status_code + n.gross_amount + key).digest("hex");
  assert.equal(isValidSignature({ ...n, signature_key }, key), true);
  assert.equal(isValidSignature({ ...n, gross_amount: "1.00", signature_key }, key), false);
  assert.equal(isValidSignature(n, key), false);
});

test("Midtrans statuses map to ours", () => {
  assert.equal(mapStatus("settlement"), "paid");
  assert.equal(mapStatus("capture", "accept"), "paid");
  assert.equal(mapStatus("capture", "challenge"), "pending");
  assert.equal(mapStatus("expire"), "failed");
  assert.equal(mapStatus("refund"), null);
});
