package com.personal.lifeos.notification

import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.widget.LifeOsWidgetProvider
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Locale
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class EmailSyncReport(
    val scannedEmails: Int,
    val recordedCount: Int,
    val redundantSkippedCount: Int,
    val summaryMessage: String
)

object BankEmailImapSync {

    private const val MAX_EMAILS_PER_SYNC = 20

    suspend fun syncInboxNow(app: LifeOsApp): Result<EmailSyncReport> = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = app.preferences
            val host = prefs.getEmailImapHost().ifBlank { "imap.gmail.com" }
            val email = prefs.getEmailImapAddress()
            val password = prefs.getEmailImapAppPassword()
            require(email.isNotBlank() && password.isNotBlank()) {
                "Isi Email & App Password IMAP terlebih dahulu untuk memindai kotak masuk."
            }

            val fetched = fetchLatestEmailsImapTls(host, 993, email, password, MAX_EMAILS_PER_SYNC)
            app.repository.ensureSeeded()

            var recorded = 0
            var redundant = 0
            val existingAll = app.repository.getAllTransactionsSnapshot().toMutableList()

            for (msg in fetched) {
                val parsedEmail = BankEmailParser.parseEmail(
                    fromHeader = msg.from,
                    subject = msg.subject,
                    body = msg.bodySnippet,
                    receivedAtMs = msg.dateMs,
                    uniqueSourceTag = "IMAP_UID:${msg.uid}"
                ) ?: continue

                val parsed = parsedEmail.parsed
                val dedup = TransactionDeduplicator.evaluateRedundancy(
                    existingTransactions = existingAll,
                    candidateWalletId = parsed.walletId,
                    candidateAmount = parsed.amount,
                    candidateType = parsed.type,
                    candidateMerchant = parsed.merchant,
                    candidateTimeMs = parsed.receivedAtMs,
                    uniqueSourceTag = parsedEmail.uniqueSourceTag,
                    referenceNumber = parsedEmail.referenceNumber
                )
                if (dedup.isRedundant) {
                    redundant++
                    TransactionDeduplicator.incrementRedundantBlocked()
                    continue
                }

                val merged = app.repository.tryMergeInternalTransfer(
                    incomingWalletId = parsed.walletId,
                    incomingAmount = parsed.amount,
                    incomingType = parsed.type,
                    incomingTimeMs = parsed.receivedAtMs,
                    incomingHintText = parsed.rawText
                )
                if (merged != null) {
                    redundant++
                    continue
                }

                val learnedRule = app.repository.resolveLearnedMerchantRule(parsed.merchant, parsed.rawText)
                val effectiveCategory = learnedRule?.preferredCategoryId ?: parsed.categoryId
                val effectiveType = when {
                    parsed.type == TxType.TRANSFER -> TxType.TRANSFER
                    learnedRule != null && learnedRule.preferredType in setOf(TxType.EXPENSE, TxType.INCOME, TxType.RECEIVABLE) ->
                        learnedRule.preferredType
                    else -> parsed.type
                }
                val effectiveTargetWallet = when {
                    parsed.suggestedTargetWalletId != null && parsed.suggestedTargetWalletId != parsed.walletId ->
                        parsed.suggestedTargetWalletId
                    learnedRule?.preferredType == TxType.TRANSFER && learnedRule.preferredTargetWalletId != parsed.walletId ->
                        learnedRule.preferredTargetWalletId
                    else -> null
                }
                val finalType = if (effectiveTargetWallet != null) TxType.TRANSFER else effectiveType

                if (finalType == TxType.TRANSFER && effectiveTargetWallet != null) {
                    app.repository.transferBetweenWalletsSilent(parsed.walletId, effectiveTargetWallet, parsed.amount)
                    recorded++
                    continue
                }

                if (prefs.confirmAutoFinanceQueueEnabled.value) {
                    app.repository.recordSkippedNotificationIfNew(
                        com.personal.lifeos.data.local.SkippedNotificationEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            packageName = parsed.packageName,
                            walletId = parsed.walletId,
                            walletName = parsed.walletDisplayName,
                            title = msg.subject.ifBlank { parsed.merchant }.take(80),
                            body = parsed.rawText.take(260),
                            detectedAmount = parsed.amount,
                            reason = com.personal.lifeos.data.FinanceCategoryCatalog.encodePendingReason(
                                txType = finalType,
                                suggestedCategoryId = effectiveCategory,
                                sourceLabel = "IMAP"
                            ),
                            receivedAtMs = parsed.receivedAtMs
                        )
                    )
                    recorded++
                    continue
                }

                val saved = app.repository.addTransaction(
                    walletId = parsed.walletId,
                    targetWalletId = effectiveTargetWallet,
                    categoryId = if (finalType == TxType.TRANSFER) "cat_transfer" else effectiveCategory,
                    amount = parsed.amount,
                    type = finalType,
                    merchant = parsed.merchant,
                    note = "Deteksi Email (${msg.subject.take(40)})",
                    source = TxSource.NOTIF_AUTO,
                    rawNotification = parsed.rawText,
                    occurredAt = parsed.receivedAtMs
                )
                existingAll.add(0, saved)
                recorded++
            }

            if (recorded > 0) {
                LifeOsWidgetProvider.refreshAll(app.applicationContext)
            }

            val summary = "Dipindai ${fetched.size} email terbaru: $recorded transaksi baru, $redundant duplikat dicegah."
            prefs.setLastEmailSyncSummary(summary)
            EmailSyncReport(
                scannedEmails = fetched.size,
                recordedCount = recorded,
                redundantSkippedCount = redundant,
                summaryMessage = summary
            )
        }
    }

    private data class RawImapMessage(
        val uid: String,
        val from: String,
        val subject: String,
        val dateMs: Long,
        val bodySnippet: String
    )

    private fun fetchLatestEmailsImapTls(
        host: String,
        port: Int,
        email: String,
        password: String,
        limit: Int
    ): List<RawImapMessage> {
        val factory = SSLSocketFactory.getDefault()
        val socket = (factory.createSocket() as SSLSocket)
        socket.connect(InetSocketAddress(host, port), 12_000)
        socket.soTimeout = 15_000
        socket.startHandshake()

        return socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.inputStream, StandardCharsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(s.outputStream, StandardCharsets.UTF_8))

            // Read server greeting
            reader.readLine()

            var tagCounter = 1
            fun sendCmd(cmd: String): List<String> {
                val tag = "A${tagCounter++}"
                writer.write("$tag $cmd\r\n")
                writer.flush()
                val lines = mutableListOf<String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    lines.add(line)
                    if (line.startsWith("$tag ")) break
                }
                val last = lines.lastOrNull().orEmpty()
                if (!last.startsWith("$tag OK", ignoreCase = true)) {
                    throw IllegalStateException("IMAP gagal ($cmd): ${last.take(120)}")
                }
                return lines
            }

            val safeEmail = email.replace("\\", "\\\\").replace("\"", "\\\"")
            val safePass = password.replace("\\", "\\\\").replace("\"", "\\\"")
            sendCmd("LOGIN \"$safeEmail\" \"$safePass\"")

            // EXAMINE opens INBOX in read-only mode (never marks emails as read!)
            val examineLines = sendCmd("EXAMINE INBOX")
            val existsCount = examineLines
                .firstOrNull { it.contains(" EXISTS", ignoreCase = true) }
                ?.trim()
                ?.removePrefix("*")
                ?.trim()
                ?.substringBefore(' ')
                ?.toIntOrNull()
                ?: 0

            if (existsCount <= 0) {
                runCatching { sendCmd("LOGOUT") }
                return@use emptyList()
            }

            val startSeq = (existsCount - limit + 1).coerceAtLeast(1)
            val fetchLines = sendCmd(
                "FETCH $startSeq:$existsCount (UID BODY.PEEK[HEADER.FIELDS (FROM SUBJECT DATE)] BODY.PEEK[TEXT]<0.1400>)"
            )
            runCatching { sendCmd("LOGOUT") }

            parseImapFetchLines(fetchLines)
        }
    }

    private fun parseImapFetchLines(lines: List<String>): List<RawImapMessage> {
        val blocks = mutableListOf<StringBuilder>()
        var current: StringBuilder? = null
        for (line in lines) {
            if (line.startsWith("* ") && line.contains(" FETCH ", ignoreCase = true)) {
                current = StringBuilder().appendLine(line)
                blocks.add(current)
            } else if (line.startsWith("A") && line.contains(" OK ", ignoreCase = true)) {
                break
            } else {
                current?.appendLine(line)
            }
        }

        val uidRegex = Regex("UID\\s+(\\d+)", RegexOption.IGNORE_CASE)
        return blocks.mapNotNull { sb ->
            val raw = sb.toString()
            val uid = uidRegex.find(raw)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            var from = ""
            var subject = ""
            var dateStr = ""
            val bodyBuilder = StringBuilder()
            var inBody = false

            for (ln in raw.lineSequence()) {
                val trimmed = ln.trim()
                when {
                    !inBody && trimmed.startsWith("From:", ignoreCase = true) ->
                        from = decodeMimeWord(trimmed.substringAfter(':').trim())
                    !inBody && trimmed.startsWith("Subject:", ignoreCase = true) ->
                        subject = decodeMimeWord(trimmed.substringAfter(':').trim())
                    !inBody && trimmed.startsWith("Date:", ignoreCase = true) ->
                        dateStr = trimmed.substringAfter(':').trim()
                    trimmed.contains("BODY[TEXT]", ignoreCase = true) -> inBody = true
                    inBody -> {
                        val plain = trimmed.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ")
                        if (plain.isNotBlank()) bodyBuilder.append(plain).append(' ')
                    }
                }
            }
            if (from.isBlank() && subject.isBlank()) return@mapNotNull null
            RawImapMessage(
                uid = uid,
                from = from,
                subject = subject,
                dateMs = parseRfc2822Date(dateStr) ?: System.currentTimeMillis(),
                bodySnippet = bodyBuilder.toString().take(1200)
            )
        }
    }

    internal fun decodeMimeWord(input: String): String {
        val regex = Regex("=\\?([^?]+)\\?([BQ])\\?([^?]+)\\?=", RegexOption.IGNORE_CASE)
        return regex.replace(input) { match ->
            val encoding = match.groupValues[2].uppercase(Locale.ROOT)
            val payload = match.groupValues[3]
            runCatching {
                when (encoding) {
                    "B" -> String(Base64.getDecoder().decode(payload), StandardCharsets.UTF_8)
                    "Q" -> payload.replace('_', ' ').replace(Regex("=([0-9A-Fa-f]{2})")) { m ->
                        m.groupValues[1].toInt(16).toChar().toString()
                    }
                    else -> match.value
                }
            }.getOrDefault(match.value)
        }
    }

    private fun parseRfc2822Date(raw: String): Long? {
        if (raw.isBlank()) return null
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "dd MMM yyyy HH:mm:ss Z",
            "EEE, d MMM yyyy HH:mm:ss Z"
        )
        for (p in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(p, Locale.US).parse(raw)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}
