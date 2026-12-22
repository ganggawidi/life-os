package com.personal.lifeos.vault

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import androidx.autofill.inline.v1.InlineSuggestionUi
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
    val username: AutofillId?,
    val password: AutofillId?,
    val webDomain: String? = null
)

private fun htmlAttr(node: AssistStructure.ViewNode, attrName: String): String {
    return node.htmlInfo?.attributes
        ?.firstOrNull { it.first.equals(attrName, ignoreCase = true) }
        ?.second
        .orEmpty()
}

private fun allNodeLabelHintsLower(node: AssistStructure.ViewNode): String {
    return buildString {
        append(node.hint.orEmpty()).append(' ')
        append(node.idEntry.orEmpty()).append(' ')
        append(node.contentDescription?.toString().orEmpty()).append(' ')
        node.htmlInfo?.attributes?.forEach { attr ->
            val k = attr.first.orEmpty()
            if (k.equals("name", true) || k.equals("id", true) || k.equals("placeholder", true) ||
                k.equals("autocomplete", true) || k.equals("aria-label", true)
            ) {
                append(attr.second.orEmpty()).append(' ')
            }
        }
    }.lowercase()
}

private fun isPasswordNode(node: AssistStructure.ViewNode): Boolean {
    val hints = node.autofillHints.orEmpty()
    if (View.AUTOFILL_HINT_PASSWORD in hints) return true
    val htmlType = htmlAttr(node, "type")
    if (htmlType.equals("password", ignoreCase = true)) return true
    val variation = node.inputType and InputType.TYPE_MASK_VARIATION
    if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    ) return true
    val label = allNodeLabelHintsLower(node)
    return listOf("password", "passwd", "sandi", "passphrase", "current-password").any { label.contains(it) }
}

private fun isUsernameOrEmailNode(node: AssistStructure.ViewNode): Boolean {
    val hints = node.autofillHints.orEmpty()
    if (View.AUTOFILL_HINT_USERNAME in hints || View.AUTOFILL_HINT_EMAIL_ADDRESS in hints) return true
    val htmlType = htmlAttr(node, "type")
    if (htmlType.equals("email", ignoreCase = true)) return true
    val variation = node.inputType and InputType.TYPE_MASK_VARIATION
    if (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
        variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
    ) return true
    val label = allNodeLabelHintsLower(node)
    return listOf("email", "e-mail", "username", "user_name", "userid", "user", "login", "akun", "surel").any {
        label.contains(it)
    }
}

private fun isPlainTextInputNode(node: AssistStructure.ViewNode): Boolean {
    val tag = node.htmlInfo?.tag.orEmpty()
    if (tag.equals("input", ignoreCase = true)) {
        val t = htmlAttr(node, "type").lowercase()
        return t.isEmpty() || t == "text" || t == "email" || t == "tel"
    }
    return node.className?.contains("EditText", ignoreCase = true) == true
}

internal fun parseNativeLogin(structure: AssistStructure): LoginFields? {
    val packageName = structure.activityComponent?.packageName ?: return null
    if (packageName in TRUSTED_BROWSER_PACKAGES) return null
    val stack = ArrayDeque<AssistStructure.ViewNode>()
    for (w in 0 until structure.windowNodeCount) {
        stack.add(structure.getWindowNodeAt(w).rootViewNode)
    }
    var visited = 0
    var username: AutofillId? = null
    var password: AutofillId? = null
    var fallbackTextBeforePassword: AutofillId? = null
    var hasFocus = false
    while (stack.isNotEmpty()) {
        if (++visited > 2500) break
        val node = stack.removeLast()
        if (node.childCount > 2500 - visited - stack.size) continue
        repeat(node.childCount) { stack.add(node.getChildAt(node.childCount - 1 - it)) }

        if (node.autofillType != View.AUTOFILL_TYPE_TEXT) continue
        val id = node.autofillId ?: continue
        when {
            isPasswordNode(node) && password == null -> {
                password = id
                hasFocus = hasFocus || node.isFocused
            }
            isUsernameOrEmailNode(node) && username == null -> {
                username = id
                hasFocus = hasFocus || node.isFocused
            }
            password == null && isPlainTextInputNode(node) -> {
                fallbackTextBeforePassword = id
                if (node.isFocused) hasFocus = true
            }
        }
    }
    val resolvedUser = username ?: if (password != null) fallbackTextBeforePassword else null
    if (resolvedUser == null && password == null) return null
    if (resolvedUser != null && resolvedUser == password) return null
    return if (hasFocus || (resolvedUser != null && password != null)) {
        LoginFields(packageName, resolvedUser, password)
    } else null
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
    var fallbackTextBeforePassword: AutofillId? = null
    var hasFocus = false

    while (stack.isNotEmpty()) {
        if (++visited > 3500) break
        val node = stack.removeLast()
        if (webDomain == null && !node.webDomain.isNullOrBlank()) {
            webDomain = normalizeWebHost(node.webDomain)
        }
        if (node.childCount > 3500 - visited - stack.size) continue
        repeat(node.childCount) { stack.add(node.getChildAt(node.childCount - 1 - it)) }

        if (node.autofillType != View.AUTOFILL_TYPE_TEXT) continue
        val id = node.autofillId ?: continue
        when {
            isPasswordNode(node) && password == null -> {
                password = id
                hasFocus = hasFocus || node.isFocused
            }
            isUsernameOrEmailNode(node) && username == null -> {
                username = id
                hasFocus = hasFocus || node.isFocused
            }
            password == null && isPlainTextInputNode(node) -> {
                fallbackTextBeforePassword = id
                if (node.isFocused) hasFocus = true
            }
        }
    }
    val domain = webDomain ?: return null
    val resolvedUser = username ?: if (password != null) fallbackTextBeforePassword else null
    if (resolvedUser == null && password == null) return null
    if (resolvedUser != null && resolvedUser == password) return null
    return if (hasFocus || (resolvedUser != null && password != null)) {
        LoginFields(packageName, resolvedUser, password, domain)
    } else null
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
        if (++visited > 3500) break
        val node = stack.removeLast()
        if (webDomain == null && !node.webDomain.isNullOrBlank()) {
            webDomain = normalizeWebHost(node.webDomain)
        }
        repeat(node.childCount) { stack.add(node.getChildAt(node.childCount - 1 - it)) }

        val textVal = node.autofillValue?.takeIf { it.isText }?.textValue?.toString()?.trim().orEmpty()
        if (textVal.isEmpty()) continue
        if (isPasswordNode(node) && passwordVal.isEmpty()) {
            passwordVal = textVal
        } else if (isUsernameOrEmailNode(node) && usernameVal.isEmpty()) {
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

    @SuppressLint("RestrictedApi")
    private fun buildInlinePresentation(request: FillRequest, title: String, subtitle: String?): InlinePresentation? {
        val spec = request.inlineSuggestionsRequest?.inlinePresentationSpecs?.firstOrNull() ?: return null
        return runCatching {
            val attribution = PendingIntent.getActivity(
                this,
                1,
                Intent(this, VaultActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
            val iconResId = resources.getIdentifier("ic_vault_autofill_key", "drawable", packageName)
            val builder = InlineSuggestionUi.newContentBuilder(attribution)
                .setTitle(title)
            if (iconResId != 0) {
                builder.setStartIcon(Icon.createWithResource(this, iconResId))
            }
            if (!subtitle.isNullOrBlank()) {
                builder.setSubtitle(subtitle)
            }
            InlinePresentation(builder.build().slice, spec, false)
        }.getOrNull()
    }

    private fun buildResponse(request: FillRequest): FillResponse? {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return null
        val fields = parseBrowserLogin(structure) ?: parseNativeLogin(structure) ?: return null
        val target = installedTarget(fields.packageName) ?: return null
        val intent = Intent(this, FillUnlockActivity::class.java).apply {
            data = Uri.fromParts("lifeos-vault-fill", UUID.randomUUID().toString(), null)
            putExtra(FILL_PACKAGE, target.packageName)
            putExtra(FILL_CERT, target.signingSha256)
            fields.webDomain?.let { putExtra(FILL_WEB_DOMAIN, it) }
            putExtra(FILL_EXPIRES, SystemClock.elapsedRealtime() + 90_000)
            fields.username?.let { putExtra(FILL_USERNAME, it) }
            fields.password?.let { putExtra(FILL_PASSWORD, it) }
        }
        val flags = PendingIntent.FLAG_ONE_SHOT or
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val authentication = PendingIntent.getActivity(this, 0, intent, flags).intentSender
        val displayTitle = "Life OS Vault"
        val displaySub = fields.webDomain ?: "Ketuk untuk isi otomatis"
        val remoteLabel = fillLabel(displayTitle, displaySub)
        val inlinePres = buildInlinePresentation(request, displayTitle, fields.webDomain)

        val dsBuilder = Dataset.Builder(remoteLabel)
        fields.username?.let { id ->
            if (inlinePres != null) dsBuilder.setValue(id, null, remoteLabel, inlinePres)
            else dsBuilder.setValue(id, null, remoteLabel)
        }
        fields.password?.let { id ->
            if (inlinePres != null) dsBuilder.setValue(id, null, remoteLabel, inlinePres)
            else dsBuilder.setValue(id, null, remoteLabel)
        }
        dsBuilder.setAuthentication(authentication)

        val respBuilder = FillResponse.Builder().addDataset(dsBuilder.build())

        if (fields.password != null) {
            val saveIds = listOfNotNull(fields.username, fields.password).toTypedArray()
            val saveType = if (fields.username != null) {
                SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD
            } else {
                SaveInfo.SAVE_DATA_TYPE_PASSWORD
            }
            respBuilder.setSaveInfo(SaveInfo.Builder(saveType, saveIds).build())
        }

        return respBuilder.build()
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

internal fun android.content.Context.fillLabel(title: String, subtitle: String = "Life OS Vault"): RemoteViews {
    val layoutId = resources.getIdentifier("vault_autofill_item", "layout", packageName)
    val titleId = resources.getIdentifier("autofill_title", "id", packageName)
    val subtitleId = resources.getIdentifier("autofill_subtitle", "id", packageName)
    if (layoutId != 0 && titleId != 0 && subtitleId != 0) {
        return RemoteViews(packageName, layoutId).apply {
            setTextViewText(titleId, title)
            setTextViewText(subtitleId, subtitle)
        }
    }
    return RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
        setTextViewText(android.R.id.text1, title)
    }
}
