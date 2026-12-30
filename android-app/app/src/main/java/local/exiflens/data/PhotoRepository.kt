package local.exiflens.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.IOException

class PhotoRepository(private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver

    private fun canReadLocation() =
        context.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** 按拍摄/添加时间倒序取最近的图片。 */
    fun recentImages(limit: Int): List<Uri> {
        val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val out = ArrayList<Uri>()
        resolver.query(
            base, arrayOf(MediaStore.Images.Media._ID), null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (out.size < limit && c.moveToNext()) {
                out += ContentUris.withAppendedId(base, c.getLong(0))
            }
        }
        return out
    }

    /** 读取 MediaStore 原始文件头（保留 GPS，需 ACCESS_MEDIA_LOCATION）。 */
    fun readScanHead(uri: Uri): ByteArray? {
        val source = if (canReadLocation()) MediaStore.setRequireOriginal(uri) else uri
        return runCatching { readHead(source) }.getOrNull()
            ?: runCatching { readHead(uri) }.getOrNull()
    }

    fun readHead(uri: Uri, max: Int = HEAD_BYTES): ByteArray {
        resolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(max)
            var n = 0
            while (n < max) {
                val r = input.read(buf, n, max - n)
                if (r < 0) break
                n += r
            }
            return buf.copyOf(n)
        }
        throw IOException("无法打开照片")
    }

    fun readAll(uri: Uri): ByteArray {
        resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                if (out.size() + r > MAX_FILE_BYTES) throw IOException("文件超过 80 MB，暂不处理")
                out.write(buf, 0, r)
            }
            return out.toByteArray()
        }
        throw IOException("无法打开照片")
    }

    fun displayName(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: "已选照片"

    /** ImageDecoder 会按 EXIF 方向自动旋转。 */
    fun thumbnail(uri: Uri, maxSide: Int = 1080): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > maxSide) {
                val s = maxSide.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * s).toInt().coerceAtLeast(1),
                    (info.size.height * s).toInt().coerceAtLeast(1),
                )
            }
        }
    }.getOrNull()

    /** 原样写入字节（零重编码）到 Pictures/ExifLens_Clean/；API 29+ 写自有文件无需权限。 */
    fun saveClean(bytes: ByteArray, fileName: String) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$CLEAN_DIR")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("无法创建相册文件")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("无法写入相册文件")).use { it.write(bytes) }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            // 只回收本次刚插入的半成品条目。
            resolver.delete(uri, null, null)
            throw e
        }
    }

    companion object {
        const val HEAD_BYTES = 128 * 1024
        const val MAX_FILE_BYTES = 80 * 1024 * 1024
        const val CLEAN_DIR = "ExifLens_Clean"
    }
}
