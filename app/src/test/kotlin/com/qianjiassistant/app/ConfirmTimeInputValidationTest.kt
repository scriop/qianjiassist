package com.qianjiassistant.app

import com.qianjiassistant.app.ui.validateTimeInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConfirmTimeInputValidationTest {

    @Test
    fun validCrossYearAndLeapDayPass() {
        val (dt1, err1) = validateTimeInputs("2023", "01", "15", "08", "05", 12)
        assertNull(err1)
        assertNotNull(dt1)
        assertEquals("2023-01-15T08:05:12", dt1!!.toString())

        val (dt2, err2) = validateTimeInputs("2024", "2", "29", "0", "59")
        assertNull(err2)
        assertNotNull(dt2)
        assertEquals(2024, dt2!!.year)
        assertEquals(29, dt2.dayOfMonth)
    }

    @Test
    fun nonLeapFeb29AndShortMonth31Rejected() {
        val (dt1, err1) = validateTimeInputs("2025", "2", "29", "8", "0")
        assertNull(dt1)
        assertEquals("日期超出当月天数", err1)

        val (dt2, err2) = validateTimeInputs("2026", "4", "31", "8", "0")
        assertNull(dt2)
        assertEquals("日期超出当月天数", err2)
    }

    @Test
    fun outOfRangeAndNonNumericRejected() {
        for (args in listOf(
            listOf("1999", "1", "1", "0", "0"),
            listOf("2101", "1", "1", "0", "0"),
            listOf("2026", "0", "1", "0", "0"),
            listOf("2026", "13", "1", "0", "0"),
            listOf("2026", "1", "0", "0", "0"),
            listOf("2026", "1", "1", "24", "0"),
            listOf("2026", "1", "1", "0", "60"),
        )) {
            val (dt, err) = validateTimeInputs(args[0], args[1], args[2], args[3], args[4])
            assertNull(dt)
            assertNotNull(err)
        }
        for (bad in listOf("", "  ", "abc")) {
            val (dt, err) = validateTimeInputs(bad, "1", "1", "0", "0")
            assertNull(dt)
            assertEquals("请完整输入年、月、日、时、分", err)
        }
    }
}
