package com.restoqr.app.data

/**
 * What a table QR code points to.
 *
 * Accepted formats:
 *   restoqr://table/{restaurantId}/{tableId}   (what printed QR codes contain)
 *   {restaurantId}/{tableId}                    (shorthand for typing a code by hand)
 */
data class TableCode(val restaurantId: String, val tableId: String) {

    fun toUri(): String = "$SCHEME://$HOST/$restaurantId/$tableId"

    companion object {
        const val SCHEME = "restoqr"
        const val HOST = "table"
        private const val PREFIX = "$SCHEME://$HOST/"
        private val ID = Regex("^[A-Za-z0-9_-]{1,64}$")

        fun parse(raw: String): TableCode? {
            val text = raw.trim()
            val path = when {
                text.startsWith(PREFIX, ignoreCase = true) -> text.substring(PREFIX.length)
                text.contains("://") -> return null
                else -> text
            }
            val parts = path.trim('/').split('/')
            if (parts.size != 2) return null
            val (restaurant, table) = parts
            if (!ID.matches(restaurant) || !ID.matches(table)) return null
            return TableCode(restaurant, table)
        }
    }
}
