package com.restoqr.app.data

import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.functions.FirebaseFunctionsException.Code
import kotlinx.coroutines.tasks.await

sealed interface PaymentStart {
    /** Open this Midtrans payment page; the order turns "paid" by itself once Midtrans confirms. */
    data class Redirect(val url: String) : PaymentStart
    /** Nothing to pay, e.g. vouchers and points covered the whole bill. */
    data object AlreadyPaid : PaymentStart
}

/**
 * Online payment goes through the createPayment Cloud Function (functions/src/index.ts),
 * which re-checks the order total and keeps the Midtrans server key off the phone.
 */
class PaymentRepository(private val functions: FirebaseFunctions) {

    suspend fun start(restaurantId: String, orderId: String): PaymentStart {
        val result = try {
            functions.getHttpsCallable("createPayment")
                .call(mapOf("restaurantId" to restaurantId, "orderId" to orderId))
                .await()
        } catch (e: FirebaseFunctionsException) {
            throw UserFacingException(e.paymentMessage())
        }
        val data = result.getData() as? Map<*, *>
        if (data?.get("paid") == true) return PaymentStart.AlreadyPaid
        val url = data?.get("redirectUrl") as? String
            ?: throw UserFacingException("Payment didn't start. Please pay at the cashier.")
        return PaymentStart.Redirect(url)
    }

    private fun FirebaseFunctionsException.paymentMessage(): String = when (code) {
        // The server sends a message meant for the guest with these.
        Code.FAILED_PRECONDITION, Code.PERMISSION_DENIED, Code.INVALID_ARGUMENT ->
            message ?: "Payment didn't start. Please pay at the cashier."
        // Usually: the function isn't deployed yet, or Midtrans is unreachable.
        Code.NOT_FOUND, Code.UNIMPLEMENTED, Code.INTERNAL, Code.UNAVAILABLE ->
            "Online payment isn't available right now. Please pay at the cashier."
        else -> "Payment didn't start. Please pay at the cashier."
    }

    companion object {
        /** Must match REGION in functions/src/index.ts. */
        const val REGION = "asia-southeast2"
    }
}
