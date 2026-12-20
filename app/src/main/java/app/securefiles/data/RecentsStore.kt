// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.data

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A file the user opened recently. */
data class RecentFile(
    val volume: Volume,
    val documentId: String,
    val name: String,
    val mimeType: String,
    val openedAt: Long,
) {
    /** A list entry for re-opening; size and date are unknown until the file is read again. */
    fun toEntry() = DocEntry(volume, documentId, name, mimeType, size = -1, lastModified = 0, flags = 0)
}

/**
 * The short list of recently opened files.
 *
 * Privacy rules: it lives in app-private storage that is excluded from every
 * backup, it is capped at [MAX_ITEMS], it can be switched off and cleared, and
 * vault files are never recorded. Only a reference is kept (where the file is
 * and what it was called), never any content.
 */
class RecentsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("recents", Context.MODE_PRIVATE)

    var items: List<RecentFile> by mutableStateOf(load())
        private set

    fun record(entry: DocEntry) {
        if (entry.volume == Volume.Vault || entry.isDirectory) return
        val fresh = RecentFile(
            volume = entry.volume,
            documentId = entry.documentId,
            name = entry.name.take(MAX_NAME_LENGTH),
            mimeType = entry.mimeType.take(MAX_NAME_LENGTH),
            openedAt = System.currentTimeMillis(),
        )
        save(listOf(fresh) + items.filterNot { it.volume == entry.volume && it.documentId == entry.documentId })
    }

    fun remove(volume: Volume, documentId: String) =
        save(items.filterNot { it.volume == volume && it.documentId == documentId })

    fun removeVolume(volume: Volume) = save(items.filterNot { it.volume == volume })

    fun clear() = save(emptyList())

    private fun save(next: List<RecentFile>) {
        val capped = next.take(MAX_ITEMS)
        val array = JSONArray()
        for (item in capped) {
            val json = JSONObject()
            when (val volume = item.volume) {
                is Volume.Saf -> json.put(KEY_TYPE, TYPE_SAF).put(KEY_ROOT, volume.treeUri.toString())
                is Volume.Local -> json.put(KEY_TYPE, TYPE_LOCAL).put(KEY_ROOT, volume.rootPath)
                Volume.Vault -> continue
            }
            json.put(KEY_ID, item.documentId).put(KEY_NAME, item.name).put(KEY_MIME, item.mimeType)
                .put(KEY_AT, item.openedAt)
            array.put(json)
        }
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
        items = capped
    }

    private fun load(): List<RecentFile> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        val result = ArrayList<RecentFile>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until minOf(array.length(), MAX_ITEMS)) {
                val json = array.getJSONObject(i)
                val root = json.getString(KEY_ROOT)
                val volume = when (json.getString(KEY_TYPE)) {
                    TYPE_SAF -> Volume.Saf(Uri.parse(root))
                    TYPE_LOCAL -> Volume.Local(root)
                    else -> continue
                }
                result += RecentFile(
                    volume = volume,
                    documentId = json.getString(KEY_ID),
                    name = json.getString(KEY_NAME),
                    mimeType = json.getString(KEY_MIME),
                    openedAt = json.getLong(KEY_AT),
                )
            }
        } catch (e: JSONException) {
            return emptyList()
        }
        return result
    }

    private companion object {
        const val MAX_ITEMS = 20
        const val MAX_NAME_LENGTH = 255
        const val KEY_ITEMS = "items"
        const val KEY_TYPE = "t"
        const val KEY_ROOT = "r"
        const val KEY_ID = "id"
        const val KEY_NAME = "n"
        const val KEY_MIME = "m"
        const val KEY_AT = "at"
        const val TYPE_SAF = "saf"
        const val TYPE_LOCAL = "local"
    }
}
