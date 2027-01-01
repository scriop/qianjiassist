package com.qianjiassistant.app.core

enum class SelectorMenuTarget { Account, Account2, Book }

data class SelectorMenuState(
    val account: Boolean = false,
    val account2: Boolean = false,
    val book: Boolean = false,
) {
    fun open(target: SelectorMenuTarget): SelectorMenuState = when (target) {
        SelectorMenuTarget.Account -> SelectorMenuState(account = true)
        SelectorMenuTarget.Account2 -> SelectorMenuState(account2 = true)
        SelectorMenuTarget.Book -> SelectorMenuState(book = true)
    }

    fun closeAll(): SelectorMenuState = SelectorMenuState()
}
