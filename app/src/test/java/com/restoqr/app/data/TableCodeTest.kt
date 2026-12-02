package com.restoqr.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TableCodeTest {

    @Test
    fun `parses full QR uri`() {
        assertEquals(TableCode("demo", "T1"), TableCode.parse("restoqr://table/demo/T1"))
    }

    @Test
    fun `parses shorthand and trims whitespace`() {
        assertEquals(TableCode("demo", "T1"), TableCode.parse("  demo/T1 "))
    }

    @Test
    fun `round trips through toUri`() {
        val code = TableCode("warung-bu-sri", "patio_2")
        assertEquals(code, TableCode.parse(code.toUri()))
    }

    @Test
    fun `rejects foreign and malformed codes`() {
        assertNull(TableCode.parse("https://example.com/demo/T1"))
        assertNull(TableCode.parse("restoqr://table/demo"))
        assertNull(TableCode.parse("demo/T1/extra"))
        assertNull(TableCode.parse("demo/../T1"))
        assertNull(TableCode.parse(""))
    }
}
