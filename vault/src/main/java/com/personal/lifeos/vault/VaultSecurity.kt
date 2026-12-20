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
    val counts = logins.groupingBy { it.password }.eachCount()
    return logins.map { login ->
        val password = login.password
        buildSet {
            if (password.codePointCount(0, password.length) < 15) add(PasswordWarning.SHORT)
            if (password.lowercase(Locale.ROOT) in commonPasswords) add(PasswordWarning.COMMON)
            if (counts.getValue(password) > 1) add(PasswordWarning.REUSED)
        }
    }
}
