package com.personal.lifeos.vault

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import java.util.UUID

internal const val FILL_PACKAGE = "vault.fill.package"
internal const val FILL_CERT = "vault.fill.cert"
internal const val FILL_EXPIRES = "vault.fill.expires"
internal const val FILL_USERNAME = "vault.fill.username"
internal const val FILL_PASSWORD = "vault.fill.password"

internal data class LoginFields(val packageName: String, val username: AutofillId, val password: AutofillId)

internal fun parseNativeLogin(structure: AssistStructure): LoginFields? {
    val packageName = structure.activityComponent?.packageName ?: return null
    if (structure.windowNodeCount != 1) return null
    val stack = ArrayDeque<AssistStructure.ViewNode>()
    stack.add(structure.getWindowNodeAt(0).rootViewNode)
    var visited = 0
    var username: AutofillId? = null
    var password: AutofillId? = null
    var hasFocus = false
    while (stack.isNotEmpty()) {
        if (++visited > 2000) return null
        val node = stack.removeLast()
        if (node.webDomain != null || node.className?.contains("WebView", ignoreCase = true) == true) return null
        if (node.childCount > 2000 - visited - stack.size) return null
        repeat(node.childCount) { stack.add(node.getChildAt(it)) }

        if (node.autofillType != View.AUTOFILL_TYPE_TEXT || node.idPackage != packageName) continue
        val hints = node.autofillHints ?: continue
        val id = node.autofillId ?: continue
        if (View.AUTOFILL_HINT_USERNAME in hints) {
            if (username != null) return null
            username = id
            hasFocus = hasFocus || node.isFocused
        }
        if (View.AUTOFILL_HINT_PASSWORD in hints) {
            if (password != null) return null
            password = id
            hasFocus = hasFocus || node.isFocused
        }
    }
    val userId = username ?: return null
    val passId = password ?: return null
    return if (hasFocus && userId != passId) LoginFields(packageName, userId, passId) else null
}

@Suppress("DEPRECATION")
@androidx.annotation.RequiresApi(30)
class VaultAutofillService : AutofillService() {
    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val response = try {
            buildResponse(request)
        } catch (_: RuntimeException) {
            null
        }
        if (!cancellationSignal.isCanceled) callback.onSuccess(response)
    }

    private fun buildResponse(request: FillRequest): FillResponse? {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return null
        val fields = parseNativeLogin(structure) ?: return null
        val target = installedTarget(fields.packageName) ?: return null
        val intent = Intent(this, FillUnlockActivity::class.java).apply {
            data = Uri.fromParts("lifeos-vault-fill", UUID.randomUUID().toString(), null)
            putExtra(FILL_PACKAGE, target.packageName)
            putExtra(FILL_CERT, target.signingSha256)
            putExtra(FILL_EXPIRES, SystemClock.elapsedRealtime() + 90_000)
            putExtra(FILL_USERNAME, fields.username)
            putExtra(FILL_PASSWORD, fields.password)
        }
        val flags = PendingIntent.FLAG_ONE_SHOT or
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val authentication = PendingIntent.getActivity(this, 0, intent, flags).intentSender
        val dataset = Dataset.Builder(fillLabel("Buka Life OS Vault"))
            .setValue(fields.username, null)
            .setValue(fields.password, null)
            .setAuthentication(authentication)
            .build()
        return FillResponse.Builder().addDataset(dataset).build()
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        callback.onFailure("Penyimpanan otomatis belum tersedia.")
    }
}

internal fun android.content.Context.fillLabel(label: String): RemoteViews =
    RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
        setTextViewText(android.R.id.text1, label)
    }
