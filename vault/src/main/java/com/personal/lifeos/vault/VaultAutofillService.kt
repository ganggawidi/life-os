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
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import java.util.UUID

internal const val FILL_PACKAGE = "vault.fill.package"
internal const val FILL_CERT = "vault.fill.cert"
internal const val FILL_WEB_DOMAIN = "vault.fill.web_domain"
internal const val FILL_EXPIRES = "vault.fill.expires"
internal const val FILL_USERNAME = "vault.fill.username"
internal const val FILL_PASSWORD = "vault.fill.password"

internal val TRUSTED_BROWSER_PACKAGES = setOf(
    "com.android.chrome",
    "com.chrome.beta",
    "com.chrome.dev",
    "com.sec.android.app.sbrowser",
    "com.brave.browser",
    "com.microsoft.emmx",
    "org.mozilla.firefox",
    "com.opera.browser",
    "com.vivaldi.browser"
)

internal data class LoginFields(
    val packageName: String,
    val username: AutofillId,
    val password: AutofillId,
    val webDomain: String? = null
)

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
        if (View.AUTOFILL_HINT_USERNAME in hints || View.AUTOFILL_HINT_EMAIL_ADDRESS in hints) {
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

internal fun parseBrowserLogin(structure: AssistStructure): LoginFields? {
    val packageName = structure.activityComponent?.packageName ?: return null
    if (packageName !in TRUSTED_BROWSER_PACKAGES) return null
    val stack = ArrayDeque<AssistStructure.ViewNode>()
    for (w in 0 until structure.windowNodeCount) {
        stack.add(structure.getWindowNodeAt(w).rootViewNode)
    }
    var visited = 0
    var webDomain: String? = null
    var username: AutofillId? = null
    var password: AutofillId? = null
    var hasFocus = false

    while (stack.isNotEmpty()) {
        if (++visited > 3000) return null
        val node = stack.removeLast()
        if (webDomain == null && !node.webDomain.isNullOrBlank()) {
            webDomain = normalizeWebHost(node.webDomain)
        }
        if (node.childCount > 3000 - visited - stack.size) return null
        repeat(node.childCount) { stack.add(node.getChildAt(it)) }

        if (node.autofillType != View.AUTOFILL_TYPE_TEXT) continue
        val id = node.autofillId ?: continue
        val hints = node.autofillHints.orEmpty()
        val htmlType = node.htmlInfo?.attributes?.firstOrNull { it.first.equals("type", ignoreCase = true) }?.second.orEmpty()
        val inputVariation = node.inputType and InputType.TYPE_MASK_VARIATION
        val isPasswordInput = View.AUTOFILL_HINT_PASSWORD in hints ||
            htmlType.equals("password", ignoreCase = true) ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        val isUsernameInput = View.AUTOFILL_HINT_USERNAME in hints ||
            View.AUTOFILL_HINT_EMAIL_ADDRESS in hints ||
            htmlType.equals("email", ignoreCase = true) ||
            htmlType.equals("text", ignoreCase = true) && (
                node.hint?.contains("email", ignoreCase = true) == true ||
                    node.hint?.contains("user", ignoreCase = true) == true ||
                    node.idEntry?.contains("user", ignoreCase = true) == true ||
                    node.idEntry?.contains("email", ignoreCase = true) == true
                )

        if (isPasswordInput && password == null) {
            password = id
            hasFocus = hasFocus || node.isFocused
        } else if (isUsernameInput && username == null) {
            username = id
            hasFocus = hasFocus || node.isFocused
        }
    }
    val domain = webDomain ?: return null
    val userId = username ?: return null
    val passId = password ?: return null
    return if (hasFocus && userId != passId) LoginFields(packageName, userId, passId, domain) else null
}

internal fun parseLoginFieldsForSave(structure: AssistStructure): Triple<String, String, String?>? {
    val packageName = structure.activityComponent?.packageName ?: return null
    val stack = ArrayDeque<AssistStructure.ViewNode>()
    for (w in 0 until structure.windowNodeCount) {
        stack.add(structure.getWindowNodeAt(w).rootViewNode)
    }
    var visited = 0
    var webDomain: String? = null
    var usernameVal = ""
    var passwordVal = ""

    while (stack.isNotEmpty()) {
        if (++visited > 3000) break
        val node = stack.removeLast()
        if (webDomain == null && !node.webDomain.isNullOrBlank()) {
            webDomain = normalizeWebHost(node.webDomain)
        }
        repeat(node.childCount) { stack.add(node.getChildAt(it)) }

        val textVal = node.autofillValue?.takeIf { it.isText }?.textValue?.toString()?.trim().orEmpty()
        if (textVal.isEmpty()) continue
        val hints = node.autofillHints.orEmpty()
        val htmlType = node.htmlInfo?.attributes?.firstOrNull { it.first.equals("type", ignoreCase = true) }?.second.orEmpty()
        val inputVariation = node.inputType and InputType.TYPE_MASK_VARIATION
        val isPasswordInput = View.AUTOFILL_HINT_PASSWORD in hints ||
            htmlType.equals("password", ignoreCase = true) ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        val isUsernameInput = View.AUTOFILL_HINT_USERNAME in hints ||
            View.AUTOFILL_HINT_EMAIL_ADDRESS in hints ||
            htmlType.equals("email", ignoreCase = true) ||
            node.hint?.contains("email", ignoreCase = true) == true ||
            node.hint?.contains("user", ignoreCase = true) == true

        if (isPasswordInput && passwordVal.isEmpty()) {
            passwordVal = textVal
        } else if (isUsernameInput && usernameVal.isEmpty()) {
            usernameVal = textVal
        }
    }
    if (passwordVal.isEmpty()) return null
    val resolvedDomain = if (packageName in TRUSTED_BROWSER_PACKAGES) webDomain else null
    return Triple(usernameVal, passwordVal, resolvedDomain)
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
        val fields = parseNativeLogin(structure) ?: parseBrowserLogin(structure) ?: return null
        val target = installedTarget(fields.packageName) ?: return null
        val intent = Intent(this, FillUnlockActivity::class.java).apply {
            data = Uri.fromParts("lifeos-vault-fill", UUID.randomUUID().toString(), null)
            putExtra(FILL_PACKAGE, target.packageName)
            putExtra(FILL_CERT, target.signingSha256)
            fields.webDomain?.let { putExtra(FILL_WEB_DOMAIN, it) }
            putExtra(FILL_EXPIRES, SystemClock.elapsedRealtime() + 90_000)
            putExtra(FILL_USERNAME, fields.username)
            putExtra(FILL_PASSWORD, fields.password)
        }
        val flags = PendingIntent.FLAG_ONE_SHOT or
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val authentication = PendingIntent.getActivity(this, 0, intent, flags).intentSender
        val displayTitle = fields.webDomain?.let { "Buka Life OS Vault ($it)" } ?: "Buka Life OS Vault"
        val dataset = Dataset.Builder(fillLabel(displayTitle))
            .setValue(fields.username, null)
            .setValue(fields.password, null)
            .setAuthentication(authentication)
            .build()

        val saveInfo = SaveInfo.Builder(
            SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD,
            arrayOf(fields.username, fields.password)
        ).build()

        return FillResponse.Builder()
            .addDataset(dataset)
            .setSaveInfo(saveInfo)
            .build()
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure
        val packageName = structure?.activityComponent?.packageName
        val extracted = structure?.let(::parseLoginFieldsForSave)
        if (packageName == null || extracted == null) {
            callback.onFailure("Data login tidak terdeteksi untuk disimpan.")
            return
        }
        val (username, password, webDomain) = extracted
        val saveIntent = Intent(this, SaveLoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            putExtra(SaveLoginActivity.EXTRA_PACKAGE, packageName)
            putExtra(SaveLoginActivity.EXTRA_WEB_DOMAIN, webDomain.orEmpty())
            putExtra(SaveLoginActivity.EXTRA_USERNAME, username)
            putExtra(SaveLoginActivity.EXTRA_PASSWORD, password)
        }
        startActivity(saveIntent)
        callback.onSuccess()
    }
}

internal fun android.content.Context.fillLabel(label: String): RemoteViews =
    RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
        setTextViewText(android.R.id.text1, label)
    }
