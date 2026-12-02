# RestoQR

Android MVP for restaurant table QR codes. A guest scans the code on their table and the app:

1. **Scans the table QR.** Uses CameraX and ML Kit. Codes can also be typed in by hand, and the phone's own camera app opens them through a deep link.
2. **Shows the menu from the database.** Items are stored in Cloud Firestore.
3. **Updates stock in real time.** "Only 3 left" and "Sold out" change live, and an order takes stock in a transaction so the last portion can't be sold twice.
4. **Tracks table occupancy.** Scanning checks you in, the table shows as occupied, and you or the staff can free it.
5. **Offers member subscriptions.** Silver and Gold tiers give a 5% or 10% discount, applied automatically at checkout.

Staff accounts get a dashboard to see and free tables, change stock, and hide items.

**Stack:** Kotlin, Jetpack Compose, Material 3, Firebase Auth (anonymous) and Cloud Firestore, CameraX, ML Kit barcode scanning.

## Setup

1. **Open the project** in Android Studio (Ladybug or newer). Gradle sync downloads everything.
   Gradle runs on **JDK 21** (pinned in `gradle/gradle-daemon-jvm.properties`), because Gradle 8.11 can't run on the JDK 25 that newer Android Studio versions bundle. If sync still reports "Incompatible Gradle JVM", go to **Settings > Build, Execution, Deployment > Build Tools > Gradle** and set **Gradle JDK** to a JDK 21.
2. **Create a Firebase project** at <https://console.firebase.google.com>.
   - Add an Android app with package name `com.restoqr.app`.
   - Download `google-services.json` into `app/`. It's gitignored, and the build fails without it.
   - In **Authentication > Sign-in method**, enable **Anonymous**.
   - In **Firestore Database**, create a database.
   - Publish the rules from [firestore.rules](firestore.rules): paste them in the console, or run `firebase deploy --only firestore:rules`.
3. **Run the app** once. It signs you in anonymously and creates `users/{your uid}`.
4. **Make yourself staff.** In the Firestore console, open `users/{your uid}`, set `role` to `staff`, then reopen the app.
5. On the home screen, open **Staff dashboard** and tap **Write demo menu & tables** (debug builds only). This creates restaurant `demo` with tables `T1` to `T6`.
6. **Test as a guest.** Tap **Scan table QR** and either scan a QR containing `restoqr://table/demo/T1` or type `demo/T1`.

## Printing table QR codes

Each table's QR code is the text `restoqr://table/{restaurantId}/{tableId}`, for example `restoqr://table/demo/T3`. Any QR generator works. The staff dashboard shows the exact text for every table.

## Data model (Firestore)

```
users/{uid}                        displayName, role (customer|staff), memberTier, memberUntil
restaurants/{rid}                  name, address
restaurants/{rid}/menu/{itemId}    name, description, category, price, stock, active
restaurants/{rid}/tables/{tid}     label, seats, occupied, occupiedBy, occupiedAt
restaurants/{rid}/orders/{oid}     uid, tableId, items[], subtotal, discount, total, memberTier, status
```

Prices are whole numbers in rupiah. The currency locale is set in [Money.kt](app/src/main/java/com/restoqr/app/data/Money.kt).

## Code map

| Path | What it does |
|---|---|
| `data/` | Firestore repositories (menu, tables, members, auth), QR parsing, demo seeder |
| `ui/scan/` | Camera permission, camera preview and QR detection, manual code entry |
| `ui/menu/` | Table check-in, live menu, cart, member discount, placing orders |
| `ui/membership/` | Tier list, subscribe, switch and cancel |
| `ui/staff/` | Occupancy overview, freeing tables, stock adjustments |
| `firestore.rules` | Who can read and write what |

## Known MVP shortcuts (fix before production)

- **Membership payments are simulated.** Order payments are real (see below), but `FakeBillingGateway` still always succeeds for subscriptions. Replace it with Google Play Billing, and have a Cloud Function verify the purchase and write `memberTier` and `memberUntil`. Then remove those two fields from the client-writable list in `firestore.rules`.
- **Totals are calculated on the phone and checked only at online payment.** `createPayment` refuses a tampered total, but orders paid in cash rely on staff checking the bill. Moving all pricing into a Cloud Function would close this fully.
- **Guest accounts are anonymous until the guest signs in with their phone.** Anything a guest earns before signing in is lost if they reinstall.
- **Tables can be held forever.** If a guest never taps "Leave table", the table stays occupied until staff free it. Consider an automatic timeout.
- **The staff screen is hard-wired to restaurant `demo`.** Add a `restaurantId` field to staff users for multiple restaurants.
- **Social features are limited to invite codes.** Reviews and photos would sit on top of this data model as `restaurants/{rid}/reviews`.
- **Referrals can be gamed with a second SIM card.** The inviter's reward needs a served order, but production apps add fraud checks.

## Online payments (Midtrans)

Guests can pay each order from the menu screen with QRIS, GoPay, ShopeePay, bank
transfer or card through [Midtrans Snap](https://docs.midtrans.com/). Staff can
always mark an order "Paid in cash" instead, so the app works without this set up.

How it fits together:

1. The app calls the `createPayment` Cloud Function (`functions/src/index.ts`).
2. The function checks the order belongs to the caller and **recalculates the
   total** from menu prices, membership, voucher and points history
   (`functions/src/pricing.ts`). A tampered order is refused.
3. It creates a Midtrans transaction and returns the payment page URL, which the
   app opens in the browser.
4. Midtrans calls `midtransNotification` when the guest pays. The function checks
   Midtrans' signature and the amount, then marks the order paid. Guest and staff
   screens update live.

The Midtrans server key lives only in Secret Manager, never in the app.

### Set up (sandbox, no real money)

Cloud Functions need the Firebase **Blaze** (pay-as-you-go) plan. Light use stays
within the free allowance.

1. Create a free account at <https://dashboard.sandbox.midtrans.com> and copy the
   **Server Key** (Settings > Access Keys, starts with `SB-Mid-server-`).
2. Install the Firebase CLI and log in: `npm install -g firebase-tools`, then `firebase login`.
3. Store the key: `firebase functions:secrets:set MIDTRANS_SERVER_KEY`
4. Deploy: `firebase deploy --only functions,firestore:rules`
5. Copy the `midtransNotification` URL the deploy prints and paste it into the
   Midtrans dashboard under Settings > Payment > Notification URL.
6. In the app: place an order, tap **Pay now**, and pay with one of Midtrans'
   [sandbox test methods](https://docs.midtrans.com/docs/testing-payment-on-sandbox)
   (e.g. the QRIS/GoPay simulator, or card `4811 1111 1111 1114`).

Function tests: `cd functions && npm test`.

To go live, use the production server key and set `MIDTRANS_ENV=production` in
`functions/.env`. Midtrans needs your business verified before it releases a
production key.
