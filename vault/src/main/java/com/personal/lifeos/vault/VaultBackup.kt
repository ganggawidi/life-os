package com.personal.lifeos.vault

import java.io.InputStream
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val backupHeader = byteArrayOf(76, 79, 86, 1)
private const val maxBackupSize = 2 * 1024 * 1024
private const val ivSize = 12
private const val keySize = 32

internal class EncryptedBackup(val file: ByteArray, val recoveryCode: String)

internal fun exportBackup(logins: List<Login>): EncryptedBackup {
    val random = SecureRandom()
    val key = ByteArray(keySize).also(random::nextBytes)
    val iv = ByteArray(ivSize).also(random::nextBytes)
    val plain = encodeLogins(logins)
    try {
        require(plain.size <= maxBackupSize - backupHeader.size - ivSize - 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(backupHeader)
        val code = Base64.getUrlEncoder().withoutPadding().encodeToString(key)
        return EncryptedBackup(backupHeader + iv + cipher.doFinal(plain), code)
    } finally {
        key.fill(0)
        plain.fill(0)
    }
}

internal fun readBackup(input: InputStream): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val count = input.read(chunk)
        if (count == -1) break
        require(output.size() + count <= maxBackupSize)
        output.write(chunk, 0, count)
    }
    val bytes = output.toByteArray()
    require(bytes.size <= maxBackupSize)
    return bytes
}

internal fun importBackup(bytes: ByteArray, recoveryCode: String): List<Login> {
    require(bytes.size in (backupHeader.size + ivSize + 16)..maxBackupSize)
    require(bytes.copyOfRange(0, backupHeader.size).contentEquals(backupHeader))
    val code = recoveryCode.trim()
    require(code.length == 43)
    val key = Base64.getUrlDecoder().decode(code)
    try {
        require(key.size == keySize)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, bytes, backupHeader.size, ivSize))
        cipher.updateAAD(backupHeader)
        val offset = backupHeader.size + ivSize
        val plain = cipher.doFinal(bytes, offset, bytes.size - offset)
        return try {
            decodeLogins(plain)
        } finally {
            plain.fill(0)
        }
    } finally {
        key.fill(0)
    }
}
