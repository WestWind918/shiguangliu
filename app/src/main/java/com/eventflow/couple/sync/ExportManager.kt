package com.eventflow.couple.sync

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.eventflow.couple.data.ApiException
import com.eventflow.couple.data.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExportResult(
    val fileName: String,
    val location: String,
    val sizeBytes: Long,
    val recordCount: Int,
    val anniversaryCount: Int,
    val photoCount: Int
)

private data class ExportPhoto(
    val id: String,
    val fileId: String,
    val contentType: String,
    val path: String,
    val bytes: ByteArray,
    val sha256: String
)

/**
 * M7 导出打包：
 * 1. GET /export 取当前情侣空间完整快照（记录/纪念日含软删除墓碑 + 照片元数据）；
 * 2. 分批换 120 秒限时链接下载原图；
 * 3. 本地生成 zip：data.json + photos/<id>.<ext> + manifest.json（schemaVersion、字节数、SHA-256）；
 * 4. 写入系统「下载」目录（API 29+ 走 MediaStore，无需存储权限；旧系统落应用专属下载目录）。
 */
class ExportManager(
    context: Context,
    private val sync: SyncManager
) {
    private val appContext = context.applicationContext

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun exportPackage(): ExportResult = withContext(Dispatchers.IO) {
        val snapshot = sync.exportSnapshot()
        val schemaVersion = snapshot.optInt("schemaVersion", 0)
        if (schemaVersion != EXPECTED_SCHEMA_VERSION) {
            throw ApiException(500, "EXPORT_SCHEMA", "导出数据版本不受支持（$schemaVersion）")
        }

        val photos = collectPhotos(snapshot)
        val downloaded = ArrayList<ExportPhoto>(photos.size)
        // 链接约 120 秒过期：小批量取链接并立即下载，避免大批量时链接过期
        for (batch in photos.chunked(PHOTO_BATCH)) {
            val urls = sync.photoDownloadUrls(batch.map { it.second })
            for ((photoId, fileId, contentType) in batch) {
                val url = urls[fileId]
                    ?: throw ApiException(502, "EXPORT_PHOTO_MISSING", "获取照片下载链接失败，请稍后重试")
                val bytes = downloadPhoto(url)
                val safeId = photoId.replace(Regex("[^A-Za-z0-9._-]"), "_")
                downloaded.add(
                    ExportPhoto(
                        id = photoId,
                        fileId = fileId,
                        contentType = contentType,
                        path = "photos/$safeId.${extensionFor(contentType)}",
                        bytes = bytes,
                        sha256 = sha256Hex(bytes)
                    )
                )
            }
        }

        val dataBytes = snapshot.toString(2).toByteArray(Charsets.UTF_8)
        val manifestBytes = buildManifest(snapshot, dataBytes, downloaded)
            .toString(2)
            .toByteArray(Charsets.UTF_8)

        val fileName = "shiguangliu-export-" +
            LocalDateTime.now().format(FILE_TIME_FORMAT) + ".zip"
        val cacheDir = File(appContext.cacheDir, "exports").apply { mkdirs() }
        val tmpZip = File(cacheDir, fileName)
        writeZip(tmpZip, dataBytes, manifestBytes, downloaded)
        val sizeBytes = tmpZip.length()

        val location = try {
            saveZip(tmpZip, fileName)
        } finally {
            tmpZip.delete()
        }
        val counts = snapshot.optJSONObject("counts") ?: JSONObject()
        ExportResult(
            fileName = fileName,
            location = location,
            sizeBytes = sizeBytes,
            recordCount = counts.optInt("recordsActive", 0),
            anniversaryCount = counts.optInt("anniversariesActive", 0),
            photoCount = downloaded.size
        )
    }

    private fun collectPhotos(snapshot: JSONObject): List<Triple<String, String, String>> {
        val array = snapshot.optJSONArray("photos") ?: return emptyList()
        val result = ArrayList<Triple<String, String, String>>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = item.str("id")
            val fileId = item.str("fileId")
            if (id.isEmpty() || fileId.isEmpty()) {
                throw ApiException(500, "EXPORT_PHOTO_INVALID", "导出数据中的照片信息不完整")
            }
            result.add(Triple(id, fileId, item.str("contentType")))
        }
        return result
    }

    private fun buildManifest(
        snapshot: JSONObject,
        dataBytes: ByteArray,
        photos: List<ExportPhoto>
    ): JSONObject {
        val files = JSONArray()
        files.put(
            JSONObject()
                .put("path", "data.json")
                .put("bytes", dataBytes.size.toLong())
                .put("sha256", sha256Hex(dataBytes))
        )
        photos.forEach { photo ->
            files.put(
                JSONObject()
                    .put("path", photo.path)
                    .put("photoId", photo.id)
                    .put("fileId", photo.fileId)
                    .put("contentType", photo.contentType)
                    .put("bytes", photo.bytes.size.toLong())
                    .put("sha256", photo.sha256)
            )
        }
        return JSONObject()
            .put("schemaVersion", EXPECTED_SCHEMA_VERSION)
            .put("app", "时光流")
            .put("packageName", "com.eventflow.couple")
            .put("exportedAt", snapshot.optLong("exportedAt", 0L))
            .put("packageCreatedAt", System.currentTimeMillis())
            .put("counts", snapshot.optJSONObject("counts") ?: JSONObject())
            .put("files", files)
    }

    private fun writeZip(
        zipFile: File,
        dataBytes: ByteArray,
        manifestBytes: ByteArray,
        photos: List<ExportPhoto>
    ) {
        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            zip.putNextEntry(ZipEntry("data.json"))
            zip.write(dataBytes)
            zip.closeEntry()
            photos.forEach { photo ->
                zip.putNextEntry(ZipEntry(photo.path))
                zip.write(photo.bytes)
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifestBytes)
            zip.closeEntry()
        }
    }

    private fun saveZip(zipFile: File, fileName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection: Uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val uri = resolver.insert(collection, values)
                ?: throw IOException("无法写入系统下载目录")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(zipFile).use { it.copyTo(out) }
                } ?: throw IOException("无法写入系统下载目录")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            return "「下载/$fileName」"
        }
        val dir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("无法访问导出目录")
        val dest = File(dir, fileName)
        FileInputStream(zipFile).use { input -> FileOutputStream(dest).use { input.copyTo(it) } }
        return dest.absolutePath
    }

    private fun downloadPhoto(url: String): ByteArray {
        val request = Request.Builder().url(url).get().build()
        try {
            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ApiException(502, "EXPORT_PHOTO_FAILED", "下载照片原图失败（${response.code}）")
                }
                return response.body?.bytes()
                    ?: throw ApiException(502, "EXPORT_PHOTO_FAILED", "下载照片原图失败")
            }
        } catch (e: IOException) {
            throw ApiException(503, "EXPORT_PHOTO_FAILED", "下载照片原图失败，请检查网络后重试")
        }
    }

    private fun extensionFor(contentType: String): String = when (contentType.lowercase()) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "bin"
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(digest.size * 2) {
            digest.forEach { byte ->
                val value = byte.toInt() and 0xff
                append(HEX[value ushr 4])
                append(HEX[value and 0x0f])
            }
        }
    }

    companion object {
        private const val EXPECTED_SCHEMA_VERSION = 3
        private const val PHOTO_BATCH = 10
        private const val HEX = "0123456789abcdef"
        private val FILE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }
}
