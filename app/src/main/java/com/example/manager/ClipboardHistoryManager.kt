package com.example.manager

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ClipboardEntry(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val imageFileName: String? = null,
    val mimeType: String? = null,
    val isScreenshot: Boolean = false,
    val sourceKey: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    var isPinned: Boolean = false
) {
    val isImage: Boolean
        get() = !imageFileName.isNullOrEmpty()
}

class ClipboardHistoryManager(
    context: Context,
    private val imageStore: ClipboardImageStore? = null
) {

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val entries = mutableListOf<ClipboardEntry>()

    companion object {
        private const val PREFS_NAME = "TesseraClipboardHistory"
        private const val KEY_HISTORY = "clipboard_entries"
        private const val MAX_UNPINNED = 30
        private const val MAX_UNPINNED_IMAGES = 15
        private const val MAX_TEXT_LENGTH = 50_000
    }

    init {
        load()
    }

    @Synchronized
    fun addEntry(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false

        val safeText = if (trimmed.length > MAX_TEXT_LENGTH) trimmed.take(MAX_TEXT_LENGTH) else trimmed

        val existingIndex = entries.indexOfFirst { !it.isImage && it.text == safeText }
        val wasPinned = if (existingIndex != -1) entries[existingIndex].isPinned else false

        if (existingIndex == 0 && !wasPinned) {
            return false
        }

        if (existingIndex != -1) {
            entries.removeAt(existingIndex)
        }

        val newEntry = ClipboardEntry(
            id = UUID.randomUUID().toString(),
            text = safeText,
            timestamp = System.currentTimeMillis(),
            isPinned = wasPinned
        )
        entries.add(0, newEntry)

        trimUnpinned()
        save()
        return true
    }

    @Synchronized
    fun addImageEntry(
        fileName: String,
        mimeType: String,
        isScreenshot: Boolean,
        sourceKey: String? = null
    ): ClipboardEntry? {
        if (fileName.isBlank()) return null

        if (!sourceKey.isNullOrBlank()) {
            val existingIdx = entries.indexOfFirst { it.isImage && it.sourceKey == sourceKey }
            if (existingIdx != -1) {
                val existing = entries.removeAt(existingIdx)
                val existingFileExists = existing.imageFileName != null &&
                    (imageStore == null || imageStore.getFile(existing.imageFileName).exists())
                val updated = if (existingFileExists) {
                    if (existing.imageFileName != fileName) {
                        imageStore?.deleteFile(fileName)
                    }
                    existing.copy(timestamp = System.currentTimeMillis())
                } else {
                    existing.copy(
                        imageFileName = fileName,
                        mimeType = mimeType,
                        isScreenshot = existing.isScreenshot || isScreenshot,
                        timestamp = System.currentTimeMillis()
                    )
                }
                entries.add(0, updated)
                save()
                return updated
            }
        }

        val newEntry = ClipboardEntry(
            id = UUID.randomUUID().toString(),
            text = "",
            imageFileName = fileName,
            mimeType = mimeType,
            isScreenshot = isScreenshot,
            sourceKey = sourceKey,
            timestamp = System.currentTimeMillis(),
            isPinned = false
        )
        entries.add(0, newEntry)
        trimUnpinned()
        save()
        return newEntry
    }

    @Synchronized
    fun hasSourceKey(sourceKey: String?): Boolean {
        if (sourceKey.isNullOrBlank()) return false
        return entries.any { it.isImage && it.sourceKey == sourceKey }
    }

    @Synchronized
    fun deleteEntry(id: String): Boolean {
        val toRemove = entries.filter { it.id == id }
        val removed = entries.removeAll { it.id == id }
        if (removed) {
            toRemove.forEach { entry ->
                if (entry.isImage) imageStore?.deleteFile(entry.imageFileName)
            }
            save()
        }
        return removed
    }

    @Synchronized
    fun togglePin(id: String): Boolean {
        val entry = entries.find { it.id == id } ?: return false
        entry.isPinned = !entry.isPinned
        save()
        return entry.isPinned
    }

    @Synchronized
    fun clearUnpinned(): Int {
        val toRemove = entries.filter { !it.isPinned }
        val removedCount = toRemove.size
        if (removedCount > 0) {
            entries.removeAll { !it.isPinned }
            toRemove.forEach { entry ->
                if (entry.isImage) imageStore?.deleteFile(entry.imageFileName)
            }
            save()
        }
        return removedCount
    }

    @Synchronized
    fun getEntries(): List<ClipboardEntry> {
        val pinned = entries.filter { it.isPinned }.sortedByDescending { it.timestamp }
        val unpinned = entries.filter { !it.isPinned }.sortedByDescending { it.timestamp }
        return pinned + unpinned
    }

    @Synchronized
    fun getPinnedEntries(): List<ClipboardEntry> = entries.filter { it.isPinned }.sortedByDescending { it.timestamp }

    @Synchronized
    fun getRecentEntries(): List<ClipboardEntry> = entries.filter { !it.isPinned }.sortedByDescending { it.timestamp }

    @Synchronized
    fun getActiveImageFileNames(): Set<String> {
        return entries.mapNotNull { it.imageFileName }.toSet()
    }

    private fun trimUnpinned() {
        val unpinnedImages = entries.filter { !it.isPinned && it.isImage }
        if (unpinnedImages.size > MAX_UNPINNED_IMAGES) {
            val excessImages = unpinnedImages.drop(MAX_UNPINNED_IMAGES).toSet()
            entries.removeAll(excessImages)
            excessImages.forEach { imageStore?.deleteFile(it.imageFileName) }
        }

        val unpinned = entries.filter { !it.isPinned }
        if (unpinned.size > MAX_UNPINNED) {
            val toRemove = unpinned.drop(MAX_UNPINNED).toSet()
            entries.removeAll(toRemove)
            toRemove.forEach { entry ->
                if (entry.isImage) imageStore?.deleteFile(entry.imageFileName)
            }
        }
    }

    private fun save() {
        try {
            val jsonArray = JSONArray()
            for (entry in entries) {
                val obj = JSONObject().apply {
                    put("id", entry.id)
                    put("text", entry.text)
                    put("timestamp", entry.timestamp)
                    put("isPinned", entry.isPinned)
                    if (entry.imageFileName != null) put("imageFileName", entry.imageFileName)
                    if (entry.mimeType != null) put("mimeType", entry.mimeType)
                    if (entry.isScreenshot) put("isScreenshot", true)
                    if (entry.sourceKey != null) put("sourceKey", entry.sourceKey)
                }
                jsonArray.put(obj)
            }
            prefs.edit().putString(KEY_HISTORY, jsonArray.toString()).apply()
        } catch (_: Exception) {
        }
    }

    private fun load() {
        entries.clear()
        val raw = prefs.getString(KEY_HISTORY, null) ?: return
        try {
            val jsonArray = JSONArray(raw)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val imgFile = obj.optString("imageFileName", "").takeIf { it.isNotEmpty() }
                if (imgFile != null && imageStore != null && !imageStore.getFile(imgFile).exists()) {
                    continue
                }
                entries.add(
                    ClipboardEntry(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        text = obj.optString("text", ""),
                        imageFileName = imgFile,
                        mimeType = obj.optString("mimeType", "").takeIf { it.isNotEmpty() },
                        isScreenshot = obj.optBoolean("isScreenshot", false),
                        sourceKey = obj.optString("sourceKey", "").takeIf { it.isNotEmpty() },
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                        isPinned = obj.optBoolean("isPinned", false)
                    )
                )
            }
        } catch (_: Exception) {
        }
    }
}
