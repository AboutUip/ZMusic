package com.kite.zmusic.ui.ai

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.kite.zmusic.data.ai.AiImagePayload
import kotlin.math.max

internal sealed interface AiImageRead {
    data class Ready(val payload: AiImagePayload, val preview: ImageBitmap) : AiImageRead
    data object TooLarge : AiImageRead
    data object Unreadable : AiImageRead
}

internal fun readAiImage(resolver: ContentResolver, uri: Uri): AiImageRead {
    val mime = resolver.getType(uri)?.substringBefore(';')?.trim().orEmpty().ifBlank { "image/jpeg" }
    val bytes = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        ?: return AiImageRead.Unreadable
    if (bytes.isEmpty()) return AiImageRead.Unreadable
    if (bytes.size > MAX_BYTES) return AiImageRead.TooLarge
    val encoded = if (bytes.size > SOFT_BYTES) {
        recompress(bytes) ?: return AiImageRead.Unreadable
    } else {
        bytes
    }
    val mediaType = if (encoded === bytes) mime else "image/jpeg"
    val preview = decodePreview(encoded) ?: return AiImageRead.Unreadable
    val payload = AiImagePayload(
        mediaType = mediaType,
        base64 = Base64.encodeToString(encoded, Base64.NO_WRAP),
    )
    return AiImageRead.Ready(payload, preview)
}

internal fun decodeAiPreview(base64: String): ImageBitmap? {
    val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return null
    return decodePreview(bytes)
}

private fun decodePreview(bytes: ByteArray): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val sample = max(1, max(bounds.outWidth, bounds.outHeight) / 320)
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    return bitmap.asImageBitmap()
}

private fun recompress(bytes: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    val stream = java.io.ByteArrayOutputStream()
    val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 82, stream)
    bitmap.recycle()
    if (!ok) return null
    val out = stream.toByteArray()
    return if (out.size > MAX_BYTES) null else out
}

private const val MAX_BYTES = 8_000_000
private const val SOFT_BYTES = 1_500_000
