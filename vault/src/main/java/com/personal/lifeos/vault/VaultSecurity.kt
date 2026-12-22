package com.personal.lifeos.vault

import java.util.Locale

internal enum class PasswordWarning {
    SHORT, COMMON, REUSED
}

private val commonPasswords = setOf(
    "password", "password123", "password123456", "passwordpassword",
    "123456789012345", "1234567890123456", "qwerty123456789", "qwertyuiopasdfgh",
    "admin123", "sandisandi", "rahasia123", "indonesia123"
)

internal fun checkPasswords(logins: List<Login>): List<Set<PasswordWarning>> {
    val loginOnly = logins.filter { it.itemType == VaultItemType.LOGIN && it.password.isNotEmpty() }
    val counts = loginOnly.groupingBy { it.password }.eachCount()
    return logins.map { login ->
        if (login.itemType != VaultItemType.LOGIN || login.password.isEmpty()) {
            emptySet()
        } else {
            val password = login.password
            buildSet {
                if (password.codePointCount(0, password.length) < 15) add(PasswordWarning.SHORT)
                if (password.lowercase(Locale.ROOT) in commonPasswords) add(PasswordWarning.COMMON)
                if ((counts[password] ?: 0) > 1) add(PasswordWarning.REUSED)
            }
        }
    }
}
