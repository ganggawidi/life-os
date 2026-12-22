package com.personal.lifeos.nfc

import java.util.Locale

internal object NfcCardParser {

    fun bytesToHex(bytes: ByteArray, separator: String = ""): String =
        bytes.joinToString(separator) { "%02X".format(Locale.ROOT, it.toInt() and 0xFF) }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "").trim()
        require(clean.length % 2 == 0)
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun isSuccessSw(resp: ByteArray?): Boolean {
        if (resp == null || resp.size < 2) return false
        val sw1 = resp[resp.size - 2].toInt() and 0xFF
        val sw2 = resp[resp.size - 1].toInt() and 0xFF
        return (sw1 == 0x90 && sw2 == 0x00) || (sw1 == 0x91 && sw2 == 0x00)
    }

    fun maskCardNumber(pan: String): String {
        val digits = pan.filter { it.isDigit() }
        if (digits.length < 8) return digits.chunked(4).joinToString(" ")
        val first4 = digits.take(4)
        val last4 = digits.takeLast(4)
        return "$first4 •••• •••• $last4"
    }

    fun formatFullCardNumber(pan: String): String =
        pan.filter { it.isDigit() }.chunked(4).joinToString(" ")

    /**
     * Parses Mandiri e-Money 4-byte little-endian balance response (`00 B5 00 00 0A`).
     */
    fun parseMandiriBalance(resp: ByteArray): Long? {
        if (!isSuccessSw(resp) || resp.size < 6) return null
        val b0 = resp[0].toLong() and 0xFF
        val b1 = resp[1].toLong() and 0xFF
        val b2 = resp[2].toLong() and 0xFF
        val b3 = resp[3].toLong() and 0xFF
        val amount = b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        return amount.takeIf { it in 0L..20_000_000L }
    }

    /**
     * Parses Mandiri e-Money 16-digit BCD card number from `00 B3 00 00 3F` (bytes 0..7).
     */
    fun parseMandiriCardNumber(resp: ByteArray): String {
        if (!isSuccessSw(resp) || resp.size < 10) return ""
        val hex = bytesToHex(resp.copyOfRange(0, 8))
        return hex.filter { it.isDigit() }.take(16)
    }

    /**
     * Parses BNI TapCash CEPAS purse response (`90 32 03 00 ...`):
     * - bytes 2..4 = 3-byte big-endian balance
     * - bytes 8..15 = 16-digit BCD CAN
     */
    fun parseTapCashPurse(resp: ByteArray): Pair<Long?, String>? {
        if (!isSuccessSw(resp) || resp.size < 18) return null
        val b0 = resp[2].toLong() and 0xFF
        val b1 = resp[3].toLong() and 0xFF
        val b2 = resp[4].toLong() and 0xFF
        val balance = (b0 shl 16) or (b1 shl 8) or b2
        val can = bytesToHex(resp.copyOfRange(8, 16)).filter { it.isDigit() }.take(16)
        return (balance.takeIf { it in 0L..20_000_000L }) to can
    }

    /**
     * Parses BRI Brizzi 4-byte balance (big-endian or little-endian) and card number.
     */
    fun parseBrizziBalance(resp: ByteArray): Long? {
        if (!isSuccessSw(resp) || resp.size < 6) return null
        val be = ((resp[0].toLong() and 0xFF) shl 24) or
            ((resp[1].toLong() and 0xFF) shl 16) or
            ((resp[2].toLong() and 0xFF) shl 8) or
            (resp[3].toLong() and 0xFF)
        if (be in 0L..20_000_000L) return be
        val le = (resp[0].toLong() and 0xFF) or
            ((resp[1].toLong() and 0xFF) shl 8) or
            ((resp[2].toLong() and 0xFF) shl 16) or
            ((resp[3].toLong() and 0xFF) shl 24)
        return le.takeIf { it in 0L..20_000_000L }
    }

    /**
     * Parses flat or nested BER-TLV bytes into a map of uppercase hex tag -> value bytes.
     * Recurses into constructed TLV tags (bit 5 of first tag byte set) so nested EMV tags
     * like 6F -> A5 -> BF0C -> 61 -> 4F / 50 and 70 -> 5A / 57 / 5F24 are all extracted cleanly.
     */
    fun parseBerTlv(data: ByteArray, stripSw: Boolean = true): Map<String, ByteArray> {
        val end = if (stripSw && data.size >= 2) data.size - 2 else data.size
        val result = LinkedHashMap<String, ByteArray>()
        parseTlvRange(data, 0, end, result, depth = 0)
        return result
    }

    private fun parseTlvRange(
        buf: ByteArray,
        start: Int,
        end: Int,
        out: MutableMap<String, ByteArray>,
        depth: Int
    ) {
        if (depth > 8) return
        var i = start
        while (i < end) {
            val first = buf[i].toInt() and 0xFF
            if (first == 0x00 || first == 0xFF) {
                i++
                continue
            }
            val isConstructed = (first and 0x20) != 0
            val tagStart = i
            i++
            if ((first and 0x1F) == 0x1F) {
                while (i < end) {
                    val b = buf[i].toInt() and 0xFF
                    i++
                    if ((b and 0x80) == 0) break
                }
            }
            if (i >= end) break
            val tagHex = bytesToHex(buf.copyOfRange(tagStart, i))

            var len = buf[i].toInt() and 0xFF
            i++
            if ((len and 0x80) != 0) {
                val numBytes = len and 0x7F
                if (numBytes == 0 || numBytes > 3 || i + numBytes > end) break
                len = 0
                repeat(numBytes) {
                    len = (len shl 8) or (buf[i].toInt() and 0xFF)
                    i++
                }
            }
            if (len < 0 || i + len > end) break
            val value = buf.copyOfRange(i, i + len)
            if (!out.containsKey(tagHex)) {
                out[tagHex] = value
            }
            if (isConstructed && len > 0) {
                parseTlvRange(buf, i, i + len, out, depth + 1)
            }
            i += len
        }
    }

    /**
     * Extracts PAN and Expiry (MM/YY) from EMV Track 2 Equivalent Data (Tag 57) or Tag 5A + 5F24.
     */
    fun extractEmvCardDetails(tlv: Map<String, ByteArray>): Triple<String, String, String> {
        var pan = ""
        var expiry = ""
        var holder = ""

        tlv["5A"]?.let { bytes ->
            pan = bytesToHex(bytes).trimEnd('F').filter { it.isDigit() }
        }
        tlv["5F24"]?.let { bytes ->
            val yymmdd = bytesToHex(bytes)
            if (yymmdd.length >= 4) {
                expiry = "${yymmdd.substring(2, 4)}/${yymmdd.substring(0, 2)}"
            }
        }
        tlv["57"]?.let { bytes ->
            val track2 = bytesToHex(bytes)
            val dIdx = track2.indexOf('D')
            if (dIdx > 0) {
                if (pan.isBlank()) {
                    pan = track2.substring(0, dIdx).filter { it.isDigit() }
                }
                if (expiry.isBlank() && dIdx + 5 <= track2.length) {
                    val yymm = track2.substring(dIdx + 1, dIdx + 5)
                    expiry = "${yymm.substring(2, 4)}/${yymm.substring(0, 2)}"
                }
            }
        }
        tlv["5F20"]?.let { bytes ->
            val raw = String(bytes, Charsets.US_ASCII).trim()
            if (raw.isNotBlank() && raw != "/") {
                holder = raw.replace('/', ' ').replace(Regex("\\s+"), " ").trim()
            }
        }
        return Triple(pan, expiry, holder)
    }

    fun detectCardNetwork(aidHex: String, pan: String, appLabel: String): String {
        val upperAid = aidHex.uppercase(Locale.ROOT)
        val upperLbl = appLabel.uppercase(Locale.ROOT)
        return when {
            upperAid.startsWith("A000000602") || upperLbl.contains("GPN") || upperLbl.contains("NSICCS") -> "GPN (Indonesia)"
            upperAid.startsWith("A000000003") || pan.startsWith("4") || upperLbl.contains("VISA") -> "Visa"
            upperAid.startsWith("A000000004") || pan.startsWith("5") || pan.startsWith("2") || upperLbl.contains("MASTER") -> "Mastercard"
            upperAid.startsWith("A000000065") || pan.startsWith("35") || upperLbl.contains("JCB") -> "JCB"
            upperAid.startsWith("A000000025") || pan.startsWith("34") || pan.startsWith("37") -> "American Express"
            appLabel.isNotBlank() -> appLabel
            else -> "Kartu Bank EMV"
        }
    }

    /**
     * Computes total PDOL data byte length from EMV Tag 9F38 so GPO can send the exact required zero-filled payload.
     */
    fun computePdolTotalLength(pdol: ByteArray?): Int {
        if (pdol == null || pdol.isEmpty()) return 0
        var total = 0
        var i = 0
        while (i < pdol.size) {
            val first = pdol[i].toInt() and 0xFF
            i++
            if ((first and 0x1F) == 0x1F) {
                while (i < pdol.size) {
                    val b = pdol[i].toInt() and 0xFF
                    i++
                    if ((b and 0x80) == 0) break
                }
            }
            if (i < pdol.size) {
                total += pdol[i].toInt() and 0xFF
                i++
            }
        }
        return total.coerceIn(0, 128)
    }
}
