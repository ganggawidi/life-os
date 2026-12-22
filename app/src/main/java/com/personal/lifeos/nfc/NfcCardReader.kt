package com.personal.lifeos.nfc

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.NfcF

internal object NfcCardReader {

    private val APDU_SELECT_MANDIRI = NfcCardParser.hexToBytes("00A40400080000000000000001")
    private val APDU_MANDIRI_INFO = NfcCardParser.hexToBytes("00B300003F")
    private val APDU_MANDIRI_BALANCE = NfcCardParser.hexToBytes("00B500000A")

    private val APDU_SELECT_FLAZZ = NfcCardParser.hexToBytes("00A404000BA0000000180F0000018001")
    private val APDU_TAPCASH_PURSE = NfcCardParser.hexToBytes("903203000A1201000000000000000000")

    private val APDU_SELECT_BRIZZI_APP = NfcCardParser.hexToBytes("905A00000300000100")
    private val APDU_BRIZZI_CARD_INFO = NfcCardParser.hexToBytes("90BD0000070000000017000000")
    private val APDU_BRIZZI_BALANCE = NfcCardParser.hexToBytes("90BD0000070100000004000000")

    private val APDU_SELECT_PPSE = NfcCardParser.hexToBytes("00A404000E325041592E5359532E444446303100")

    fun readTag(tag: Tag): ScannedNfcCard {
        val uidHex = NfcCardParser.bytesToHex(tag.id ?: ByteArray(0), ":")
        val isoDep = IsoDep.get(tag)
        if (isoDep != null) {
            return readIsoDepCard(isoDep, uidHex)
        }
        val nfcF = NfcF.get(tag)
        if (nfcF != null) {
            return ScannedNfcCard(
                uidHex = uidHex,
                category = NfcCardCategory.TRANSIT_OR_ACCESS,
                issuerName = "Kartu FeliCa / KMT Commuter",
                networkLabel = "NFC-F (FeliCa)",
                cardNumberMasked = uidHex,
                balanceReadable = false,
                statusNote = "UID kartu KMT/FeliCa berhasil dibaca. Anda dapat menyimpan kartu ini dan mencatat saldo terakhir secara manual."
            )
        }
        return ScannedNfcCard(
            uidHex = uidHex,
            category = NfcCardCategory.TRANSIT_OR_ACCESS,
            issuerName = "Kartu NFC / Akses",
            networkLabel = tag.techList.firstOrNull()?.substringAfterLast('.') ?: "NFC",
            cardNumberMasked = uidHex,
            balanceReadable = false,
            statusNote = "Chip NFC dikenali lewat UID. Kartu tetap bisa disimpan ke aplikasi."
        )
    }

    private fun readIsoDepCard(isoDep: IsoDep, uidHex: String): ScannedNfcCard {
        return try {
            isoDep.connect()
            isoDep.timeout = 4500

            // 1. Try Mandiri e-Money
            tryMandiriEmoney(isoDep, uidHex)?.let { return it }

            // 2. Try BNI TapCash (CEPAS)
            tryBniTapCash(isoDep, uidHex)?.let { return it }

            // 3. Try BRI Brizzi
            tryBriBrizzi(isoDep, uidHex)?.let { return it }

            // 4. Try BCA Flazz
            tryBcaFlazz(isoDep, uidHex)?.let { return it }

            // 5. Try Contactless ATM / Debit / Credit (EMV PPSE)
            tryEmvBankCard(isoDep, uidHex)?.let { return it }

            // 6. Generic ISO-DEP Card Fallback
            ScannedNfcCard(
                uidHex = uidHex,
                category = NfcCardCategory.EMONEY,
                issuerName = "Kartu Chip ISO-DEP",
                networkLabel = "ISO 14443-4",
                cardNumberMasked = uidHex,
                balanceReadable = false,
                statusNote = "Kartu chip NFC berhasil terdeteksi. Saldo terkunci penerbit, tetapi kartu tetap bisa disimpan & diperbarui saldonya."
            )
        } catch (e: Exception) {
            ScannedNfcCard(
                uidHex = uidHex,
                category = NfcCardCategory.TRANSIT_OR_ACCESS,
                issuerName = "Kartu NFC",
                cardNumberMasked = uidHex,
                balanceReadable = false,
                statusNote = "Kartu bergeser terlalu cepat saat dibaca (${e.message ?: "coba tempel 1-2 detik lebih lama"})."
            )
        } finally {
            runCatching { isoDep.close() }
        }
    }

    private fun tryMandiriEmoney(isoDep: IsoDep, uidHex: String): ScannedNfcCard? {
        val sel = runCatching { isoDep.transceive(APDU_SELECT_MANDIRI) }.getOrNull() ?: return null
        if (!NfcCardParser.isSuccessSw(sel)) return null

        val infoResp = runCatching { isoDep.transceive(APDU_MANDIRI_INFO) }.getOrNull()
        val balResp = runCatching { isoDep.transceive(APDU_MANDIRI_BALANCE) }.getOrNull()
        val cardNum = infoResp?.let { NfcCardParser.parseMandiriCardNumber(it) }.orEmpty()
        val balance = balResp?.let { NfcCardParser.parseMandiriBalance(it) }

        if (cardNum.isBlank() && balance == null) return null
        return ScannedNfcCard(
            uidHex = uidHex,
            category = NfcCardCategory.EMONEY,
            issuerName = "Mandiri e-Money",
            networkLabel = "ISO 7816-4",
            cardNumberFull = NfcCardParser.formatFullCardNumber(cardNum),
            cardNumberMasked = if (cardNum.isNotBlank()) NfcCardParser.maskCardNumber(cardNum) else uidHex,
            balanceRupiah = balance,
            balanceReadable = balance != null,
            statusNote = if (balance != null) {
                "Saldo offline Mandiri e-Money berhasil dibaca langsung dari chip."
            } else {
                "Kartu Mandiri e-Money terdeteksi."
            }
        )
    }

    private fun tryBniTapCash(isoDep: IsoDep, uidHex: String): ScannedNfcCard? {
        val resp = runCatching { isoDep.transceive(APDU_TAPCASH_PURSE) }.getOrNull() ?: return null
        val parsed = NfcCardParser.parseTapCashPurse(resp) ?: return null
        val (balance, can) = parsed
        return ScannedNfcCard(
            uidHex = uidHex,
            category = NfcCardCategory.EMONEY,
            issuerName = "BNI TapCash",
            networkLabel = "CEPAS",
            cardNumberFull = NfcCardParser.formatFullCardNumber(can),
            cardNumberMasked = if (can.isNotBlank()) NfcCardParser.maskCardNumber(can) else uidHex,
            balanceRupiah = balance,
            balanceReadable = balance != null,
            statusNote = if (balance != null) {
                "Saldo offline BNI TapCash berhasil dibaca langsung dari chip."
            } else {
                "Kartu BNI TapCash terdeteksi."
            }
        )
    }

    private fun tryBriBrizzi(isoDep: IsoDep, uidHex: String): ScannedNfcCard? {
        val sel = runCatching { isoDep.transceive(APDU_SELECT_BRIZZI_APP) }.getOrNull() ?: return null
        if (!NfcCardParser.isSuccessSw(sel)) return null

        val infoResp = runCatching { isoDep.transceive(APDU_BRIZZI_CARD_INFO) }.getOrNull()
        val balResp = runCatching { isoDep.transceive(APDU_BRIZZI_BALANCE) }.getOrNull()
        val balance = balResp?.let { NfcCardParser.parseBrizziBalance(it) }
        val cardNum = if (infoResp != null && NfcCardParser.isSuccessSw(infoResp) && infoResp.size >= 11) {
            NfcCardParser.bytesToHex(infoResp.copyOfRange(3, 11)).filter { it.isDigit() }.take(16)
        } else ""

        return ScannedNfcCard(
            uidHex = uidHex,
            category = NfcCardCategory.EMONEY,
            issuerName = "BRI Brizzi",
            networkLabel = "DESFire",
            cardNumberFull = NfcCardParser.formatFullCardNumber(cardNum),
            cardNumberMasked = if (cardNum.isNotBlank()) NfcCardParser.maskCardNumber(cardNum) else uidHex,
            balanceRupiah = balance,
            balanceReadable = balance != null,
            statusNote = if (balance != null) {
                "Saldo offline BRI Brizzi berhasil dibaca langsung dari chip."
            } else {
                "Kartu BRI Brizzi terdeteksi. Anda dapat menyimpan kartu dan memperbarui saldo."
            }
        )
    }

    private fun tryBcaFlazz(isoDep: IsoDep, uidHex: String): ScannedNfcCard? {
        val sel = runCatching { isoDep.transceive(APDU_SELECT_FLAZZ) }.getOrNull() ?: return null
        if (!NfcCardParser.isSuccessSw(sel)) return null
        return ScannedNfcCard(
            uidHex = uidHex,
            category = NfcCardCategory.EMONEY,
            issuerName = "BCA Flazz",
            networkLabel = "Flazz Chip",
            cardNumberMasked = uidHex,
            balanceReadable = false,
            statusNote = "BCA Flazz terdeteksi! Saldo Flazz Gen 2 dikunci oleh chip keamanan SAM BCA, namun kartu dapat disimpan & diperbarui saldonya 1 ketukan di sini."
        )
    }

    private fun tryEmvBankCard(isoDep: IsoDep, uidHex: String): ScannedNfcCard? {
        val ppse = runCatching { isoDep.transceive(APDU_SELECT_PPSE) }.getOrNull() ?: return null
        if (!NfcCardParser.isSuccessSw(ppse)) return null

        val ppseTlv = NfcCardParser.parseBerTlv(ppse)
        val aidBytes = ppseTlv["4F"] ?: return null
        val aidHex = NfcCardParser.bytesToHex(aidBytes)
        val appLabel = ppseTlv["50"]?.let { String(it, Charsets.US_ASCII).trim() }.orEmpty()

        val selectAidCmd = ByteArray(6 + aidBytes.size).apply {
            this[0] = 0x00; this[1] = 0xA4.toByte(); this[2] = 0x04; this[3] = 0x00
            this[4] = aidBytes.size.toByte()
            System.arraycopy(aidBytes, 0, this, 5, aidBytes.size)
            this[5 + aidBytes.size] = 0x00
        }
        val aidResp = runCatching { isoDep.transceive(selectAidCmd) }.getOrNull() ?: return null
        if (!NfcCardParser.isSuccessSw(aidResp)) return null

        val aidTlv = NfcCardParser.parseBerTlv(aidResp)
        val pdolLen = NfcCardParser.computePdolTotalLength(aidTlv["9F38"])

        val gpoCmd = ByteArray(8 + pdolLen).apply {
            this[0] = 0x80.toByte(); this[1] = 0xA8.toByte(); this[2] = 0x00; this[3] = 0x00
            this[4] = (2 + pdolLen).toByte()
            this[5] = 0x83.toByte()
            this[6] = pdolLen.toByte()
            // remaining pdolLen bytes stay 0x00; last byte Le = 0x00
        }

        val collectedTlv = LinkedHashMap<String, ByteArray>()
        collectedTlv.putAll(aidTlv)

        val gpoResp = runCatching { isoDep.transceive(gpoCmd) }.getOrNull()
        if (gpoResp != null && NfcCardParser.isSuccessSw(gpoResp)) {
            collectedTlv.putAll(NfcCardParser.parseBerTlv(gpoResp))
        }

        // Read standard EMV records (SFI 1..3, Record 1..4) until we have PAN + Expiry
        for (sfi in 1..3) {
            for (rec in 1..4) {
                val p2 = ((sfi shl 3) or 0x04).toByte()
                val readRec = byteArrayOf(0x00, 0xB2.toByte(), rec.toByte(), p2, 0x00)
                val recResp = runCatching { isoDep.transceive(readRec) }.getOrNull() ?: continue
                if (NfcCardParser.isSuccessSw(recResp)) {
                    collectedTlv.putAll(NfcCardParser.parseBerTlv(recResp))
                    if (collectedTlv.containsKey("5A") || collectedTlv.containsKey("57")) break
                }
            }
            if (collectedTlv.containsKey("5A") || collectedTlv.containsKey("57")) break
        }

        val (pan, expiry, holder) = NfcCardParser.extractEmvCardDetails(collectedTlv)
        val finalLabel = appLabel.ifBlank {
            collectedTlv["50"]?.let { String(it, Charsets.US_ASCII).trim() }.orEmpty()
        }
        val network = NfcCardParser.detectCardNetwork(aidHex, pan, finalLabel)

        return ScannedNfcCard(
            uidHex = uidHex,
            category = NfcCardCategory.BANK_CARD,
            issuerName = finalLabel.ifBlank { network },
            networkLabel = network,
            cardNumberFull = NfcCardParser.formatFullCardNumber(pan),
            cardNumberMasked = if (pan.isNotBlank()) NfcCardParser.maskCardNumber(pan) else uidHex,
            expiryMmYy = expiry,
            cardholderName = holder,
            balanceRupiah = null,
            balanceReadable = false,
            statusNote = "Kartu ATM/Debit/Kredit EMV terdeteksi. Saldo tabungan tidak disimpan di chip kartu—tautkan ke Dompet Bank Life OS untuk melihat saldo rekening, & simpan nomor kartu aman ke Life OS Vault."
        )
    }
}
