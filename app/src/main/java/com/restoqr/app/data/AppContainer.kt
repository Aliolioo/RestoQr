package com.restoqr.app.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions

/** Manual dependency injection: one instance of each repository for the whole app. */
class AppContainer {
    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    val authRepository = AuthRepository(auth, db)
    val menuRepository = MenuRepository(db)
    val tableRepository = TableRepository(db)
    val orderRepository = OrderRepository(db)
    val memberRepository = MemberRepository(db)
    val voucherRepository = VoucherRepository(db)
    val referralRepository = ReferralRepository(db)
    val paymentRepository = PaymentRepository(FirebaseFunctions.getInstance(PaymentRepository.REGION))
    val billing: BillingGateway = FakeBillingGateway()
    val demoSeeder = DemoSeeder(db)
}
