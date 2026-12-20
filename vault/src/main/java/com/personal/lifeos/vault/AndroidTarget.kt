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
    logins.filter { it.androidTarget == target }
