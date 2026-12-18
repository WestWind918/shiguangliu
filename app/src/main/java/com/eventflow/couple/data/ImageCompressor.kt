package com.eventflow.couple.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.roundToInt

/**
 * 客户端照片压缩（v4.4 收紧）：最长边不超过 1280px，JPEG 质量从 85 递减到 25，
 * 目标不超过 1MB（服务端上限 2MB，留 base64 与网关余量，同时把上传流量压到最低）。
 * API 28+ 用 ImageDecoder（自动按 EXIF 摆正方向），26–27 用 BitmapFactory 采样兜底。
 * 裁剪预览用 1600px（显示用，不直接上传）。
 */
object ImageCompressor {
    private const val MAX_DIMENSION = 1280
    private const val CROP_MAX_DIMENSION = 1600
    const val TARGET_MAX_BYTES = 1_000_000
    private const val SERVER_MAX_BYTES = 2 * 1024 * 1024

    fun compressToJpeg(context: Context, uri: Uri): ByteArray {
        val bitmap = decodeScaled(context.contentResolver, uri, MAX_DIMENSION)
        return try {
            compressBitmap(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /** 给裁剪界面用的预览图：最长边不超过 1600px，EXIF 已摆正。 */
    fun decodeForCrop(context: Context, uri: Uri): Bitmap =
        decodeScaled(context.contentResolver, uri, CROP_MAX_DIMENSION)

    /** 把已经裁好的 Bitmap 压成 ≤1MB 的 JPEG（不回收传入的 bitmap，由调用方负责）。 */
    fun compressBitmap(bitmap: Bitmap): ByteArray {
        var quality = 85
        var out = encode(bitmap, quality)
        while (out.size() > TARGET_MAX_BYTES && quality > 25) {
            quality -= 10
            out = encode(bitmap, quality)
        }
        if (out.size() > TARGET_MAX_BYTES) {
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * 0.7f).roundToInt().coerceAtLeast(1),
                (bitmap.height * 0.7f).roundToInt().coerceAtLeast(1),
                true
            )
            try {
                out = encode(scaled, 70)
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }
        if (out.size() > SERVER_MAX_BYTES) {
            throw IOException("照片压缩后仍超过 2MB，请换一张更小的图")
        }
        return out.toByteArray()
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArrayOutputStream {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out
    }

    private fun decodeScaled(resolver: ContentResolver, uri: Uri, maxDimension: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(resolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val longest = maxOf(width, height)
                if (longest > maxDimension) {
                    val scale = maxDimension.toFloat() / longest
                    decoder.setTargetSize(
                        (width * scale).roundToInt().coerceAtLeast(1),
                        (height * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("读取图片失败")
        }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IOException("读取图片失败")
    }
}
