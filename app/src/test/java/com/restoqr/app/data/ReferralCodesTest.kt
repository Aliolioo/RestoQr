package com.restoqr.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReferralCodesTest {

    @Test fun `generated codes are valid`() {
        val random = Random(42)
        repeat(100) {
            val code = ReferralCodes.generate(random)
            assertEquals(code, ReferralCodes.normalize(code))
        }
    }

    @Test fun `typed codes are cleaned up`() =
        assertEquals("K7QM2X", ReferralCodes.normalize(" k7q-m2x "))

    @Test fun `confusable characters are rejected`() {
        assertNull(ReferralCodes.normalize("K7QM2O")) // letter O
        assertNull(ReferralCodes.normalize("K7QM21")) // digit 1
        assertNull(ReferralCodes.normalize("K7QM2"))
    }

    @Test fun `phone numbers are masked`() {
        assertEquals("+62812 •••• 7890", ReferralCodes.maskPhone("+6281234567890"))
        assertEquals("A friend", ReferralCodes.maskPhone(null))
    }

    @Test fun `share text contains the code`() =
        assertTrue(ReferralCodes.shareText("K7QM2X").contains("K7QM2X"))
}
