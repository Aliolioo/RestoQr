package com.restoqr.app.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId

/*
 * Firestore layout
 *
 * users/{uid}                                   -> UserProfile
 * restaurants/{restaurantId}                    -> Restaurant
 * restaurants/{restaurantId}/menu/{itemId}      -> MenuItem      (stock updates live)
 * restaurants/{restaurantId}/tables/{tableId}   -> DiningTable   (occupancy updates live)
 * restaurants/{restaurantId}/orders/{orderId}   -> written by MenuRepository.placeOrder
 * users/{uid}/points/{entryId}                  -> PointsEntry   (loyalty points history)
 * users/{uid}/vouchers/{voucherId}              -> Voucher
 * users/{uid}/referrals/{friendUid}             -> Referral      (friends this user invited)
 * referralCodes/{code}                          -> { uid }       (invite code lookup)
 * payments/{providerOrderId}                    -> server only   (Midtrans attempts, see functions/)
 *
 * Every class needs default values so Firestore can deserialize it.
 * Money is stored as Long in the smallest currency unit (see Money.kt).
 */

data class Restaurant(
    @DocumentId val id: String = "",
    val name: String = "",
    val address: String = "",
)

data class MenuItem(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val category: String = "",
    val price: Long = 0,
    val stock: Long = 0,
    val active: Boolean = true,
) {
    val soldOut: Boolean get() = !active || stock <= 0
}

data class DiningTable(
    @DocumentId val id: String = "",
    val label: String = "",
    val seats: Long = 0,
    val occupied: Boolean = false,
    /** uid of the guest who scanned in, or [WALK_IN] when staff seated guests by hand. */
    val occupiedBy: String? = null,
    val occupiedAt: Timestamp? = null,
    /** Top-left corner on the floor plan, in grid units. Negative = not placed yet. */
    val x: Double = -1.0,
    val y: Double = -1.0,
    /** One of [TableShape] names, lowercase. */
    val shape: String = TableShape.SQUARE.key,
) {
    companion object {
        const val WALK_IN = "walk-in"
    }
}

val DiningTable.tableShape: TableShape get() = TableShape.fromKey(shape)
val DiningTable.isWalkIn: Boolean get() = occupied && occupiedBy == DiningTable.WALK_IN

/** Footprint on the floor plan in grid units, chairs included. */
enum class TableShape(val key: String, val displayName: String, val width: Float, val height: Float) {
    ROUND("round", "Round", 2.6f, 2.6f),
    SQUARE("square", "Square", 3f, 3f),
    LONG("long", "Long", 4.6f, 3f);

    companion object {
        fun fromKey(key: String?): TableShape = entries.firstOrNull { it.key == key } ?: SQUARE
    }
}

data class OrderLine(
    val itemId: String = "",
    val name: String = "",
    val price: Long = 0,
    val qty: Long = 0,
)

data class Order(
    @DocumentId val id: String = "",
    val uid: String = "",
    val tableId: String = "",
    val items: List<OrderLine> = emptyList(),
    val subtotal: Long = 0,
    val discount: Long = 0,
    val total: Long = 0,
    val memberTier: String = MemberTier.NONE.name,
    /** Points the guest spent on this order, and the rupiah taken off for them. */
    val pointsRedeemed: Long = 0,
    val pointsDiscount: Long = 0,
    /** Set when staff mark the order served and the points are credited. */
    val pointsEarned: Long? = null,
    /** The voucher used on this order, if any, and what it took off. */
    val voucherId: String? = null,
    val voucherTitle: String? = null,
    val voucherDiscount: Long = 0,
    /** Staff already sent this guest a voucher for this order. */
    val voucherGifted: Boolean = false,
    /** See [PaymentStatus]. Only staff and the payment server may change it. */
    val paymentStatus: String = PaymentStatus.UNPAID,
    /** "cash", or the Midtrans payment type, e.g. "qris", "gopay", "bank_transfer", "credit_card". */
    val paymentMethod: String? = null,
    val paidAt: Timestamp? = null,
    val status: String = OrderStatus.PLACED,
    val createdAt: Timestamp? = null,
)

object OrderStatus {
    const val PLACED = "placed"
    const val PREPARING = "preparing"
    const val SERVED = "served"

    /** The status an order moves to when staff tap its action button, or null when done. */
    fun next(status: String): String? = when (status) {
        PLACED -> PREPARING
        PREPARING -> SERVED
        else -> null
    }
}

val Order.isOpen: Boolean get() = status == OrderStatus.PLACED || status == OrderStatus.PREPARING

object PaymentStatus {
    const val UNPAID = "unpaid"
    /** The guest chose a method (e.g. bank transfer) and Midtrans is waiting for the money. */
    const val PENDING = "pending"
    const val PAID = "paid"

    fun methodName(method: String?): String = when (method) {
        "cash" -> "Cash"
        "qris" -> "QRIS"
        "gopay" -> "GoPay"
        "shopeepay" -> "ShopeePay"
        "bank_transfer", "echannel", "permata" -> "Bank transfer"
        "credit_card" -> "Card"
        "voucher" -> "Vouchers and points"
        null -> "Online"
        else -> method.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

val Order.isPaid: Boolean get() = paymentStatus == PaymentStatus.PAID

data class UserProfile(
    @DocumentId val uid: String = "",
    val displayName: String = "",
    /** E.164, set once the user signs in with their phone; null for guest accounts. */
    val phoneNumber: String? = null,
    /** "customer" or "staff". Staff can only be granted from the Firebase console. */
    val role: String = ROLE_CUSTOMER,
    val memberTier: String = MemberTier.NONE.name,
    val memberUntil: Timestamp? = null,
    /** Loyalty points balance; see Points.kt for the rules. */
    val points: Long = 0,
    /** Set once by the user, for the birthday voucher. */
    val birthdayMonth: Long? = null,
    val birthdayDay: Long? = null,
    /** This user's invite code, once they've opened Invite friends. */
    val referralCode: String? = null,
    /** Who invited this user (uid and the code they typed); set once. */
    val referredBy: String? = null,
    val referredByCode: String? = null,
    /** Set by staff once the inviter has been rewarded for this user's first served order. */
    val referralRewarded: Boolean = false,
) {
    companion object {
        const val ROLE_CUSTOMER = "customer"
        const val ROLE_STAFF = "staff"
    }
}

val UserProfile.isStaff: Boolean get() = role == UserProfile.ROLE_STAFF

val UserProfile.isGuest: Boolean get() = phoneNumber == null

data class PointsEntry(
    @DocumentId val id: String = "",
    /** Positive when earned, negative when redeemed. */
    val delta: Long = 0,
    val reason: String = EARNED,
    val orderId: String = "",
    val restaurantId: String = "",
    val createdAt: Timestamp? = null,
) {
    companion object {
        const val EARNED = "earned"
        const val REDEEMED = "redeemed"
    }
}

data class Voucher(
    @DocumentId val id: String = "",
    val title: String = "",
    val source: String = "",
    /** Vouchers.TYPE_AMOUNT (value in rupiah) or Vouchers.TYPE_PERCENT (value in %). */
    val type: String = "amount",
    val value: Long = 0,
    /** Cap for percent vouchers; 0 = no cap. */
    val maxDiscount: Long = 0,
    val minSpend: Long = 0,
    val expiresAt: Timestamp? = null,
    val usedAt: Timestamp? = null,
    val usedOrderId: String? = null,
    val createdAt: Timestamp? = null,
)

data class Referral(
    /** The invited friend's uid. */
    @DocumentId val id: String = "",
    val maskedPhone: String = "",
    /** True once the friend's first order was served and the inviter got their voucher. */
    val rewarded: Boolean = false,
    val rewardedAt: Timestamp? = null,
    val createdAt: Timestamp? = null,
)

fun Voucher.isActive(now: Timestamp = Timestamp.now()): Boolean =
    usedAt == null && usedOrderId == null && (expiresAt == null || expiresAt > now)

/** The tier currently in effect: NONE if the membership has lapsed. */
fun UserProfile.activeTier(now: Timestamp = Timestamp.now()): MemberTier {
    val tier = MemberTier.fromName(memberTier)
    val until = memberUntil ?: return MemberTier.NONE
    return if (until > now) tier else MemberTier.NONE
}

enum class MemberTier(
    val displayName: String,
    val monthlyPrice: Long,
    val discountPercent: Int,
    val pointsMultiplier: Long,
    val perks: List<String>,
) {
    NONE("Guest", 0, 0, 1, emptyList()),
    SILVER(
        "Silver", 49_000, 5, 2,
        listOf("5% off every order", "2x loyalty points", "Priority table notifications"),
    ),
    GOLD(
        "Gold", 99_000, 10, 3,
        listOf("10% off every order", "3x loyalty points", "Members-only menu specials", "Free dessert monthly"),
    );

    companion object {
        fun fromName(name: String?): MemberTier = entries.firstOrNull { it.name == name } ?: NONE
        val purchasable: List<MemberTier> get() = listOf(SILVER, GOLD)
    }
}
