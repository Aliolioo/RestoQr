package com.restoqr.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneNumbersTest {

    @Test fun `local number with leading zero gets the country code`() =
        assertEquals("+6281234567890", PhoneNumbers.normalize("0812-3456-7890"))

    @Test fun `number without zero or country code gets the country code`() =
        assertEquals("+6281234567890", PhoneNumbers.normalize("812 3456 7890"))

    @Test fun `country code without plus is kept`() =
        assertEquals("+6281234567890", PhoneNumbers.normalize("6281234567890"))

    @Test fun `international numbers keep their own country`() {
        assertEquals("+60123456789", PhoneNumbers.normalize("+60 12-345 6789"))
        assertEquals("+60123456789", PhoneNumbers.normalize("0060123456789"))
    }

    @Test fun `rejects letters and wrong lengths`() {
        assertNull(PhoneNumbers.normalize("0812abc"))
        assertNull(PhoneNumbers.normalize("0812"))
        assertNull(PhoneNumbers.normalize("+1234567890123456"))
        assertNull(PhoneNumbers.normalize(""))
    }
}
