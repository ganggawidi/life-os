package com.personal.lifeos.vault

import android.content.Context
import android.content.pm.PackageManager
import java.security.MessageDigest

internal data class AndroidTarget(val packageName: String, val signingSha256: String)

@Suppress("DEPRECATION")
@androidx.annotation.RequiresApi(28)
internal fun Context.installedTarget(packageName: String): AndroidTarget? {
    if (packageName == this.packageName || !packageName.matches(Regex("[a-zA-Z][a-zA-Z0-9_.]{1,254}"))) {
        return null
    }
    return try {
        val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signer = info.signingInfo?.apkContentsSigners?.singleOrNull() ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
        AndroidTarget(packageName, digest.joinToString("") { "%02x".format(it.toInt() and 0xff) })
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

internal fun loginsForTarget(logins: List<Login>, target: AndroidTarget): List<Login> =
    logins.filter { it.itemType == VaultItemType.LOGIN && it.androidTarget == target }

internal fun normalizeWebHost(raw: String?): String? {
    val trimmed = raw?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty()
    if (trimmed.isEmpty()) return null
    val withoutScheme = trimmed
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .substringBefore(':')
        .removePrefix("www.")
        .trim('.')
    if (withoutScheme.isEmpty() || !withoutScheme.contains('.') || withoutScheme.contains(' ')) return null
    if (withoutScheme.all { it.isDigit() || it == '.' }) return null
    return withoutScheme
}

internal fun baseRegistrableDomain(host: String): String {
    val parts = host.split('.').filter { it.isNotBlank() }
    if (parts.size <= 2) return host
    val lastTwo = "${parts[parts.size - 2]}.${parts.last()}"
    val multiTlds = setOf("co.id", "or.id", "ac.id", "go.id", "web.id", "co.uk", "com.au", "co.jp", "com.sg")
    return if (lastTwo in multiTlds && parts.size >= 3) {
        "${parts[parts.size - 3]}.$lastTwo"
    } else {
        lastTwo
    }
}

internal fun loginsForWebDomain(logins: List<Login>, webDomain: String): List<Login> {
    val targetHost = normalizeWebHost(webDomain) ?: return emptyList()
    val targetBase = baseRegistrableDomain(targetHost)
    return logins.filter { login ->
        if (login.itemType != VaultItemType.LOGIN) return@filter false
        val savedHost = normalizeWebHost(login.url) ?: return@filter false
        savedHost == targetHost || baseRegistrableDomain(savedHost) == targetBase
    }
}
