package com.qianjiassistant.app

import com.qianjiassistant.app.core.SelectorMenuState
import com.qianjiassistant.app.core.SelectorMenuTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectorMenuStateTest {
    @Test
    fun openingAccountClosesBookAndAccount2() {
        val state = SelectorMenuState(account2 = true, book = true).open(SelectorMenuTarget.Account)
        assertTrue(state.account)
        assertFalse(state.book)
        assertFalse(state.account2)
    }

    @Test
    fun openingBookClosesAccountAndAccount2() {
        val state = SelectorMenuState(account = true, account2 = true).open(SelectorMenuTarget.Book)
        assertTrue(state.book)
        assertFalse(state.account)
        assertFalse(state.account2)
    }

    @Test
    fun openingTransferTargetClosesMainAccountAndBookAndCloseAllResets() {
        val state = SelectorMenuState(account = true, book = true).open(SelectorMenuTarget.Account2)
        assertTrue(state.account2)
        assertFalse(state.account)
        assertFalse(state.book)
        assertEquals(SelectorMenuState(), state.closeAll())
    }
}
