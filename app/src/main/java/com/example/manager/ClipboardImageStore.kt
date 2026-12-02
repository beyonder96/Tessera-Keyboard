package com.example.manager

import android.Manifest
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

/**
 * Manages safe local caching, thumbnail decoding, and FileProvider URI generation
 * for pasted screenshots and clipboard images so InputConnectionCompat.commitContent
 * works reliably across third-party apps (WhatsApp, Telegram, Instagram, Chrome, etc.).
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

    fun hasImageMediaPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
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

    fun ingestFromUri(
        sourceUri: Uri,
        mimeType: String,
        isScreenshot: Boolean,
        sourceKey: String = sourceUri.toString()
    ): CachedClipboardImage? {
        val ext = extensionForMime(mimeType)
        val fileName = "img_${UUID.randomUUID()}.$ext"
        val tempFile = File(imagesDir, "$fileName.tmp")
        val targetFile = File(imagesDir, fileName)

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

            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            val providerUri = getContentUri(fileName) ?: run {
                targetFile.delete()
                return null
            }

            CachedClipboardImage(
                fileName = fileName,
                contentUri = providerUri,
                mimeType = mimeType,
                isScreenshot = isScreenshot,
                sourceKey = sourceKey
            )
        } catch (_: Exception) {
            try { tempFile.delete() } catch (_: Exception) {}
            try { targetFile.delete() } catch (_: Exception) {}
            null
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
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.IS_PENDING
            )
        } else {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.DATA
            )
        }

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media.IS_PENDING} = 0"
        } else {
            "${MediaStore.Images.Media.DATE_ADDED} >= ?"
        }
        val selectionArgs = arrayOf(cutoffSeconds.toString())
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        return try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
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
                    val mime = cursor.getString(mimeCol)?.takeIf { it.startsWith("image/") } ?: "image/png"
                    val dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                    val path = if (pathCol >= 0) cursor.getString(pathCol) ?: "" else ""

                    val isScreenshot =
                        path.contains("screenshot", ignoreCase = true) ||
                            path.contains("screen_shot", ignoreCase = true) ||
                            path.contains("screen capture", ignoreCase = true) ||
                            path.contains("captura", ignoreCase = true) ||
                            path.contains("print", ignoreCase = true) ||
                            name.contains("screenshot", ignoreCase = true) ||
                            name.contains("screen_shot", ignoreCase = true) ||
                            name.contains("captura", ignoreCase = true) ||
                            name.contains("print", ignoreCase = true)

                    if (isScreenshot) {
                        val contentUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        return MediaStoreScreenshot(
                            uri = contentUri,
                            mimeType = mime,
                            sourceKey = "ms:$id:$dateAdded"
                        )
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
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
    }
}
