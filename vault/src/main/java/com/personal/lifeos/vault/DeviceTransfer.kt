package com.personal.lifeos.vault

import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.hybrid.HybridConfig2026
import com.google.crypto.tink.hybrid.PredefinedHybridParameters
import java.security.MessageDigest
import java.util.Locale

private val transferParameters = PredefinedHybridParameters.HPKE_XWING_HKDF_SHA256_CHACHA20_POLY1305
private val transferContext = "LifeOS Vault device transfer v1".toByteArray(Charsets.UTF_8)
internal const val MAX_TRANSFER_REQUEST = 4096

internal class TransferReceiver private constructor(
    val request: ByteArray,
    private val decryptor: HybridDecrypt
) {
    fun decrypt(packageBytes: ByteArray, expectedCode: String): List<Login> {
        require(matchesTransferCode(packageBytes, expectedCode))
        val plaintext = decryptor.decrypt(packageBytes, transferContext)
        return try {
            decodeLogins(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    companion object {
        fun create(): TransferReceiver {
            val config = HybridConfig2026.get()
            val key = KeysetHandle.generateNew(transferParameters, config)
            return TransferReceiver(
                TinkProtoKeysetFormat.serializeKeysetWithoutSecret(key.publicKeysetHandle, config),
                key.getPrimitive(config, HybridDecrypt::class.java)
            )
        }
    }
}

internal fun encryptTransfer(request: ByteArray, expectedCode: String, logins: List<Login>): ByteArray {
    require(request.size in 1..MAX_TRANSFER_REQUEST)
    require(matchesTransferCode(request, expectedCode))
    require(logins.isNotEmpty())
    val config = HybridConfig2026.get()
    val key = TinkProtoKeysetFormat.parseKeysetWithoutSecret(request, config)
    require(key.size() == 1 && key.primary.key.parameters == transferParameters)
    val plaintext = encodeLogins(logins)
    return try {
        // Keep the resulting HPKE package below the file reader's size limit.
        require(plaintext.size <= 2 * 1024 * 1024 - 4096)
        key.getPrimitive(config, HybridEncrypt::class.java).encrypt(plaintext, transferContext)
    } finally {
        plaintext.fill(0)
    }
}

internal fun transferCode(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).take(16)
        .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }

internal fun matchesTransferCode(bytes: ByteArray, entered: String): Boolean {
    val normalized = entered.filterNot { it.isWhitespace() || it == '-' }.lowercase(Locale.ROOT)
    return normalized.length == 32 && MessageDigest.isEqual(
        transferCode(bytes).toByteArray(Charsets.US_ASCII),
        normalized.toByteArray(Charsets.US_ASCII)
    )
}
