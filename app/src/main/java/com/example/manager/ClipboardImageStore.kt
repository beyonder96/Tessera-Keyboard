package com.example.manager

import android.Manifest
import android.content.ClipDescription
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class CachedClipboardImage(
    val fileName: String,
    val contentUri: Uri,
    val mimeType: String,
    val isScreenshot: Boolean,
    val sourceKey: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class PreparedCommitImage(
    val contentUri: Uri,
    val mimeType: String
)

/**
 * Manages safe local caching, MIME normalization/transcoding, thumbnail decoding,
 * and FileProvider URI generation for pasted screenshots and clipboard images so
 * InputConnectionCompat.commitContent works reliably across third-party apps.
 */
class ClipboardImageStore(private val context: Context) {

    private val imagesDir: File by lazy {
        File(context.cacheDir, DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    private val authority: String
        get() = "${context.packageName}.fileprovider"

    private val thumbnailCache = object : LruCache<String, Bitmap>(24) {}

    fun getFile(fileName: String): File = File(imagesDir, fileName)

    fun getContentUri(fileName: String): Uri? {
        val file = getFile(fileName)
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            FileProvider.getUriForFile(context, authority, file)
        } catch (_: Exception) {
            null
        }
    }

    fun hasFullImageMediaPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasImageMediaPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            hasFullImageMediaPermission() ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        } else {
            hasFullImageMediaPermission()
        }
    }

    fun loadThumbnail(fileName: String, targetSizePx: Int = 112): Bitmap? {
        thumbnailCache.get(fileName)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        val file = getFile(fileName)
        if (!file.exists() || file.length() <= 0L) return null

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sampleSize > targetSizePx * 2) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            thumbnailCache.put(fileName, bmp)
            bmp
        } catch (_: Exception) {
            null
        }
    }

    fun normalizeConcreteMimeType(mimeType: String?): String? {
        val raw = mimeType?.substringBefore(';')?.trim()?.lowercase() ?: return null
        if (raw.isEmpty() || !raw.startsWith("image/") || raw == "image/*") return null
        return when (raw) {
            "image/jpg", "image/pjpeg" -> "image/jpeg"
            "image/x-png" -> "image/png"
            else -> raw
        }
    }

    fun detectFileMimeType(file: File): String? {
        if (!file.exists() || file.length() <= 0L) return null
        val headerMime = detectMimeFromHeader(file)
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return headerMime
            normalizeConcreteMimeType(bounds.outMimeType) ?: headerMime
        } catch (_: Exception) {
            headerMime
        }
    }

    private fun detectMimeFromHeader(file: File): String? {
        return try {
            val header = ByteArray(12)
            val read = file.inputStream().use { it.read(header) }
            if (read >= 8 &&
                header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
                header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
            ) {
                "image/png"
            } else if (read >= 3 &&
                header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
            ) {
                "image/jpeg"
            } else if (read >= 6 &&
                header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte()
            ) {
                "image/gif"
            } else if (read >= 12 &&
                header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
                header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
            ) {
                "image/webp"
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun ingestFromUri(
        sourceUri: Uri,
        mimeType: String,
        isScreenshot: Boolean,
        sourceKey: String = sourceUri.toString()
    ): CachedClipboardImage? {
        val tempFile = File(imagesDir, "tmp_${UUID.randomUUID()}.part")
        var targetFile: File? = null

        return try {
            var copiedBytes = 0L
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        copiedBytes += read
                        if (copiedBytes > MAX_IMAGE_BYTES) {
                            throw IllegalStateException("Image exceeds max allowed size")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: return null

            if (copiedBytes <= 0L) {
                tempFile.delete()
                return null
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
            val headerMime = detectMimeFromHeader(tempFile)
            if ((bounds.outWidth <= 0 || bounds.outHeight <= 0) && headerMime == null) {
                tempFile.delete()
                return null
            }

            val resolvedMime = normalizeConcreteMimeType(bounds.outMimeType)
                ?: headerMime
                ?: normalizeConcreteMimeType(mimeType)
                ?: "image/png"
            val ext = extensionForMime(resolvedMime)
            val fileName = "img_${UUID.randomUUID()}.$ext"
            val dest = File(imagesDir, fileName)
            targetFile = dest

            if (!tempFile.renameTo(dest)) {
                tempFile.copyTo(dest, overwrite = true)
                tempFile.delete()
            }

            val providerUri = getContentUri(fileName) ?: run {
                dest.delete()
                return null
            }

            CachedClipboardImage(
                fileName = fileName,
                contentUri = providerUri,
                mimeType = resolvedMime,
                isScreenshot = isScreenshot,
                sourceKey = sourceKey
            )
        } catch (_: Exception) {
            try { tempFile.delete() } catch (_: Exception) {}
            try { targetFile?.delete() } catch (_: Exception) {}
            null
        }
    }

    fun prepareForSupportedMimes(
        fileName: String,
        currentMimeType: String,
        supportedMimes: Array<String>
    ): PreparedCommitImage? {
        if (supportedMimes.isEmpty()) return null
        val sourceFile = getFile(fileName)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        val sourceUri = getContentUri(fileName) ?: return null

        val concreteMime = detectFileMimeType(sourceFile)
            ?: normalizeConcreteMimeType(currentMimeType)
            ?: "image/png"

        for (supported in supportedMimes) {
            if (ClipDescription.compareMimeTypes(concreteMime, supported)) {
                return PreparedCommitImage(sourceUri, concreteMime)
            }
            if (concreteMime == "image/jpeg" && supported.equals("image/jpg", ignoreCase = true)) {
                return PreparedCommitImage(sourceUri, supported)
            }
        }

        val targetMime = selectConvertibleMime(supportedMimes) ?: return null
        val format = when (targetMime.lowercase()) {
            "image/png" -> Bitmap.CompressFormat.PNG
            "image/jpeg", "image/jpg" -> Bitmap.CompressFormat.JPEG
            "image/webp" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            else -> return null
        }

        val convertedFileName = "conv_${UUID.randomUUID()}.${extensionForMime(targetMime)}"
        val convertedFile = getFile(convertedFileName)
        var bitmap: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sampleSize > MAX_TRANSCODE_DIM_PX) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            bitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts) ?: return null

            FileOutputStream(convertedFile).use { out ->
                val ok = bitmap.compress(format, 92, out)
                out.flush()
                if (!ok) {
                    convertedFile.delete()
                    return null
                }
            }
            val convertedUri = getContentUri(convertedFileName) ?: run {
                convertedFile.delete()
                return null
            }
            PreparedCommitImage(convertedUri, targetMime)
        } catch (_: Exception) {
            try { convertedFile.delete() } catch (_: Exception) {}
            null
        } finally {
            try { bitmap?.recycle() } catch (_: Exception) {}
        }
    }

    private fun selectConvertibleMime(supportedMimes: Array<String>): String? {
        val preferredOrder = listOf("image/png", "image/jpeg", "image/jpg", "image/webp")
        for (preferred in preferredOrder) {
            val found = supportedMimes.firstOrNull { it.equals(preferred, ignoreCase = true) }
            if (found != null) return found
        }
        return null
    }

    fun isScreenshotUri(uri: Uri): Boolean {
        val uriStr = uri.toString()
        if (isScreenshotNameOrPath(uriStr)) return true
        if (uri.authority != MediaStore.AUTHORITY || !hasImageMediaPermission()) return false

        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.RELATIVE_PATH)
        } else {
            arrayOf(MediaStore.Images.Media.DATA)
        }
        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    for (i in 0 until cursor.columnCount) {
                        val value = cursor.getString(i) ?: continue
                        if (isScreenshotNameOrPath(value)) return true
                    }
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    data class MediaStoreScreenshot(
        val uri: Uri,
        val mimeType: String,
        val sourceKey: String
    )

    fun findRecentScreenshot(cutoffSeconds: Long): MediaStoreScreenshot? {
        if (!hasImageMediaPermission()) return null

        val uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.DATE_MODIFIED,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.IS_PENDING
            )
        } else {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.DATE_MODIFIED,
                MediaStore.Images.Media.DATA
            )
        }

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "(${MediaStore.Images.Media.DATE_ADDED} >= ? OR ${MediaStore.Images.Media.DATE_MODIFIED} >= ?) AND ${MediaStore.Images.Media.IS_PENDING} = 0"
        } else {
            "(${MediaStore.Images.Media.DATE_ADDED} >= ? OR ${MediaStore.Images.Media.DATE_MODIFIED} >= ?)"
        }
        val cutoffStr = cutoffSeconds.toString()
        val selectionArgs = arrayOf(cutoffStr, cutoffStr)
        val sortOrder = "${MediaStore.Images.Media.DATE_MODIFIED} DESC, ${MediaStore.Images.Media.DATE_ADDED} DESC"

        return try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val dateAddedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val dateModifiedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                val nameCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                } else -1
                val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val mime = normalizeConcreteMimeType(cursor.getString(mimeCol)) ?: "image/png"
                    val dateAdded = if (dateAddedCol >= 0) cursor.getLong(dateAddedCol) else 0L
                    val dateModified = if (dateModifiedCol >= 0) cursor.getLong(dateModifiedCol) else 0L
                    val stamp = maxOf(dateAdded, dateModified)
                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                    val path = if (pathCol >= 0) cursor.getString(pathCol) ?: "" else ""

                    if (isScreenshotNameOrPath(path) || isScreenshotNameOrPath(name)) {
                        val contentUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        return MediaStoreScreenshot(
                            uri = contentUri,
                            mimeType = mime,
                            sourceKey = "ms:$id:$stamp"
                        )
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun isScreenshotNameOrPath(value: String): Boolean {
        if (value.isBlank()) return false
        return value.contains("screenshot", ignoreCase = true) ||
            value.contains("screen_shot", ignoreCase = true) ||
            value.contains("screen capture", ignoreCase = true) ||
            value.contains("screencap", ignoreCase = true) ||
            value.contains("captura", ignoreCase = true) ||
            value.contains("print", ignoreCase = true)
    }

    fun deleteFile(fileName: String?) {
        if (fileName.isNullOrBlank()) return
        thumbnailCache.remove(fileName)
        try {
            val f = getFile(fileName)
            if (f.exists()) f.delete()
        } catch (_: Exception) {}
    }

    fun pruneUnused(activeFileNames: Set<String>) {
        try {
            val now = System.currentTimeMillis()
            imagesDir.listFiles()?.forEach { file ->
                if (file.isFile && !activeFileNames.contains(file.name) && (now - file.lastModified() > 30_000L)) {
                    thumbnailCache.remove(file.name)
                    file.delete()
                }
            }
        } catch (_: Exception) {}
    }

    private fun extensionForMime(mimeType: String): String {
        return when {
            mimeType.contains("png", ignoreCase = true) -> "png"
            mimeType.contains("webp", ignoreCase = true) -> "webp"
            mimeType.contains("gif", ignoreCase = true) -> "gif"
            else -> "jpg"
        }
    }

    companion object {
        private const val DIR_NAME = "clipboard_images"
        private const val MAX_IMAGE_BYTES = 16L * 1024L * 1024L
        private const val MAX_TRANSCODE_DIM_PX = 3072
    }
}
