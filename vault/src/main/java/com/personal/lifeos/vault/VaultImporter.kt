package com.personal.lifeos.vault

import java.util.Locale
import org.json.JSONObject

internal data class VaultImportParseResult(
    val sourceFormat: String,
    val items: List<Login>,
    val skippedRows: Int
)

internal data class VaultMergeResult(
    val merged: List<Login>,
    val addedCount: Int,
    val duplicateCount: Int,
    val truncatedCount: Int
)

internal object VaultImporter {

    fun parseExportText(rawText: String): VaultImportParseResult {
        val cleaned = rawText.removePrefix("\uFEFF").trim()
        require(cleaned.isNotEmpty()) { "Berkas kosong." }
        return if (cleaned.startsWith("{")) {
            parseBitwardenJson(cleaned)
        } else {
            parseCsvExport(cleaned)
        }
    }

    fun mergeImportedLogins(existing: List<Login>, imported: List<Login>): VaultMergeResult {
        val seen = existing.map { dedupKey(it) }.toHashSet()
        val out = existing.toMutableList()
        var added = 0
        var duplicates = 0
        var truncated = 0

        for (item in imported) {
            val key = dedupKey(item)
            if (!seen.add(key)) {
                duplicates++
                continue
            }
            if (out.size >= VaultStore.MAX_ITEMS) {
                truncated++
                continue
            }
            out.add(item)
            added++
        }
        return VaultMergeResult(
            merged = out,
            addedCount = added,
            duplicateCount = duplicates,
            truncatedCount = truncated
        )
    }

    private fun dedupKey(item: Login): String =
        "${item.itemType.key}|${item.label.trim().lowercase(Locale.ROOT)}|${item.username.trim().lowercase(Locale.ROOT)}|${item.password}"

    internal fun extractTotpSeed(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val candidate = if (trimmed.startsWith("otpauth://", ignoreCase = true)) {
            Regex("[?&]secret=([^&]+)", RegexOption.IGNORE_CASE)
                .find(trimmed)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                .orEmpty()
        } else {
            trimmed
        }
        if (candidate.isEmpty()) return null
        return normalizeTotpSeed(candidate)?.takeIf { it.isNotEmpty() }
    }

    private fun parseBitwardenJson(jsonText: String): VaultImportParseResult {
        val root = JSONObject(jsonText)
        if (root.optBoolean("encrypted", false)) {
            throw IllegalArgumentException("Berkas JSON Bitwarden masih terenkripsi. Ekspor sebagai JSON (Unencrypted) terlebih dahulu.")
        }
        val folderMap = mutableMapOf<String, String>()
        val foldersArr = root.optJSONArray("folders")
        if (foldersArr != null) {
            for (i in 0 until foldersArr.length()) {
                val f = foldersArr.optJSONObject(i) ?: continue
                val id = f.optString("id", "")
                val name = f.optString("name", "").trim()
                if (id.isNotEmpty() && name.isNotEmpty()) folderMap[id] = name.take(40)
            }
        }

        val itemsArr = root.optJSONArray("items")
            ?: throw IllegalArgumentException("Format JSON tidak memiliki daftar 'items'.")

        val parsed = mutableListOf<Login>()
        var skipped = 0

        for (i in 0 until itemsArr.length()) {
            val obj = itemsArr.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim().take(120)
            val notes = obj.optString("notes", "").trim().take(1500)
            val folderId = obj.optString("folderId", "")
            val folder = folderMap[folderId]?.ifBlank { "Pribadi" } ?: "Pribadi"
            val isFavorite = obj.optBoolean("favorite", false)
            val bwType = obj.optInt("type", 1)

            when (bwType) {
                1 -> { // Login
                    val loginObj = obj.optJSONObject("login")
                    val username = loginObj?.optString("username", "").orEmpty().trim().take(256)
                    val password = loginObj?.optString("password", "").orEmpty().take(512)
                    val totpSeed = extractTotpSeed(loginObj?.optString("totp", ""))
                    val uris = loginObj?.optJSONArray("uris")
                    val url = uris?.optJSONObject(0)?.optString("uri", "").orEmpty().trim().take(256)
                    if (name.isBlank() && url.isBlank()) {
                        skipped++
                        continue
                    }
                    parsed.add(
                        Login(
                            label = name.ifBlank { url.removePrefix("https://").removePrefix("http://").substringBefore('/') },
                            username = username,
                            password = password,
                            totpSeed = totpSeed,
                            itemType = VaultItemType.LOGIN,
                            url = url,
                            notes = notes,
                            folder = folder,
                            isFavorite = isFavorite
                        )
                    )
                }
                2 -> { // Secure Note
                    if (name.isBlank() && notes.isBlank()) {
                        skipped++
                        continue
                    }
                    parsed.add(
                        Login(
                            label = name.ifBlank { "Catatan Rahasia" },
                            username = "",
                            password = "",
                            itemType = VaultItemType.NOTE,
                            notes = notes,
                            folder = folder,
                            isFavorite = isFavorite
                        )
                    )
                }
                3 -> { // Card
                    val card = obj.optJSONObject("card")
                    val number = card?.optString("number", "").orEmpty().trim().take(64)
                    val code = card?.optString("code", "").orEmpty().trim().take(16)
                    val brand = card?.optString("brand", "").orEmpty().trim()
                    val expM = card?.optString("expMonth", "").orEmpty().trim()
                    val expY = card?.optString("expYear", "").orEmpty().trim()
                    val holder = card?.optString("cardholderName", "").orEmpty().trim()
                    val cardNotes = buildString {
                        if (holder.isNotBlank()) append("Pemegang: $holder")
                        if (expM.isNotBlank() || expY.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append("Exp: $expM/$expY")
                        }
                        if (notes.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(notes)
                        }
                    }.take(1500)
                    parsed.add(
                        Login(
                            label = name.ifBlank { brand.ifBlank { "Kartu Bank" } },
                            username = number,
                            password = code,
                            itemType = VaultItemType.CARD,
                            url = brand.take(64),
                            notes = cardNotes,
                            folder = folder,
                            isFavorite = isFavorite
                        )
                    )
                }
                4 -> { // Identity
                    val idObj = obj.optJSONObject("identity")
                    val first = idObj?.optString("firstName", "").orEmpty().trim()
                    val last = idObj?.optString("lastName", "").orEmpty().trim()
                    val fullName = "$first $last".trim()
                    val ssn = idObj?.optString("ssn", "").orEmpty().trim()
                    val passport = idObj?.optString("passportNumber", "").orEmpty().trim()
                    val email = idObj?.optString("email", "").orEmpty().trim()
                    val phone = idObj?.optString("phone", "").orEmpty().trim()
                    val idNotes = buildString {
                        if (fullName.isNotBlank()) appendLine("Nama: $fullName")
                        if (email.isNotBlank()) appendLine("Email: $email")
                        if (phone.isNotBlank()) appendLine("Telepon: $phone")
                        if (notes.isNotBlank()) append(notes)
                    }.trim().take(1500)
                    parsed.add(
                        Login(
                            label = name.ifBlank { fullName.ifBlank { "Identitas" } },
                            username = ssn.ifBlank { passport },
                            password = "",
                            itemType = VaultItemType.IDENTITY,
                            notes = idNotes,
                            folder = folder,
                            isFavorite = isFavorite
                        )
                    )
                }
                else -> skipped++
            }
        }

        return VaultImportParseResult(
            sourceFormat = "Bitwarden JSON",
            items = parsed,
            skippedRows = skipped
        )
    }

    private fun parseCsvExport(csvText: String): VaultImportParseResult {
        val rows = parseRfc4180Csv(csvText)
        if (rows.size < 2) throw IllegalArgumentException("Berkas CSV tidak memiliki baris data.")

        val headers = rows[0].map { it.trim().lowercase(Locale.ROOT) }
        fun idxOf(vararg candidates: String): Int =
            candidates.firstNotNullOfOrNull { c -> headers.indexOf(c).takeIf { it >= 0 } } ?: -1

        val isBitwardenCsv = headers.contains("login_username") || headers.contains("login_password")
        val isOnePasswordCsv = headers.contains("otpauth") || (headers.contains("title") && headers.contains("website"))

        val nameIdx = idxOf("name", "title", "service", "account", "website")
        val userIdx = idxOf("login_username", "username", "email", "user", "login")
        val passIdx = idxOf("login_password", "password", "pass", "sandi")
        val urlIdx = idxOf("login_uri", "url", "website", "uri", "origin")
        val totpIdx = idxOf("login_totp", "otpauth", "totp", "otp", "2fa")
        val noteIdx = idxOf("notes", "note", "catatan", "extra")
        val folderIdx = idxOf("folder", "group", "grouping", "category")
        val favIdx = idxOf("favorite", "starred", "favourite")
        val typeIdx = idxOf("type")

        if (nameIdx < 0 && urlIdx < 0) {
            throw IllegalArgumentException("Header CSV tidak dikenali. Gunakan ekspor Bitwarden, Chrome/Edge, atau 1Password.")
        }

        val formatName = when {
            isBitwardenCsv -> "Bitwarden CSV"
            isOnePasswordCsv -> "1Password CSV"
            else -> "Chrome / Browser CSV"
        }

        val parsed = mutableListOf<Login>()
        var skipped = 0

        for (r in 1 until rows.size) {
            val row = rows[r]
            if (row.all { it.isBlank() }) continue

            fun cell(idx: Int): String = if (idx in row.indices) row[idx].trim() else ""

            val rawType = cell(typeIdx).lowercase(Locale.ROOT)
            val itemType = when {
                rawType.contains("note") -> VaultItemType.NOTE
                rawType.contains("card") -> VaultItemType.CARD
                rawType.contains("identity") -> VaultItemType.IDENTITY
                rawType.contains("wifi") -> VaultItemType.WIFI
                else -> VaultItemType.LOGIN
            }

            val url = cell(urlIdx).take(256)
            val label = cell(nameIdx).ifBlank {
                url.removePrefix("https://").removePrefix("http://").substringBefore('/')
            }.take(120)
            val username = cell(userIdx).take(256)
            val password = cell(passIdx).take(512)
            val notes = cell(noteIdx).take(1500)
            val folder = cell(folderIdx).ifBlank { "Pribadi" }.take(40)
            val fav = cell(favIdx).let { it == "1" || it.equals("true", ignoreCase = true) }
            val totpSeed = extractTotpSeed(cell(totpIdx))

            if (label.isBlank() && password.isBlank() && notes.isBlank()) {
                skipped++
                continue
            }

            parsed.add(
                Login(
                    label = label.ifBlank { "Akun Impor" },
                    username = username,
                    password = password,
                    totpSeed = totpSeed,
                    itemType = itemType,
                    url = url,
                    notes = notes,
                    folder = folder,
                    isFavorite = fav
                )
            )
        }

        return VaultImportParseResult(
            sourceFormat = formatName,
            items = parsed,
            skippedRows = skipped
        )
    }

    private fun parseRfc4180Csv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val n = text.length

        while (i < n) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < n && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < n && text[i + 1] == '\n') i++
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = mutableListOf()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = mutableListOf()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow)
        }
        return rows
    }
}
