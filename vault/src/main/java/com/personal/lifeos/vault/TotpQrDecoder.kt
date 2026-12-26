package com.personal.lifeos.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

internal object TotpQrDecoder {

    fun decodeQrTextFromBitmap(bitmap: Bitmap): String? {
        val scaled = if (bitmap.width > 1200 || bitmap.height > 1200) {
            val ratio = minOf(1200f / bitmap.width, 1200f / bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        val w = scaled.width
        val h = scaled.height
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)

        val source = RGBLuminanceSource(w, h, pixels)
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true
        )
        val reader = MultiFormatReader()
        // 1. Standard HybridBinarizer
        runCatching {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text?.trim()
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }

        // 2. Inverted luminance (untuk QR code pada layar dark mode)
        return runCatching {
            reader.decode(BinaryBitmap(HybridBinarizer(source.invert())), hints).text?.trim()
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun decodeTotpSeedFromBitmap(bitmap: Bitmap): String? {
        val text = decodeQrTextFromBitmap(bitmap) ?: return null
        return VaultImporter.extractTotpSeed(text)
    }

    fun decodeTotpSeedFromUri(context: Context, uri: Uri): String? {
        val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: return null
        return try {
            decodeTotpSeedFromBitmap(bmp)
        } finally {
            bmp.recycle()
        }
    }
}
