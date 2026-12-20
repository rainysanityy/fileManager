// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri

/**
 * Handing a document to another app.
 *
 * Rules: content:// URIs only (never file://), a one-shot READ grant for that
 * single document (never WRITE, never persistable, never the tree), and always
 * the system chooser so the user sees which app receives the file.
 */
object SafeIntents {

    private const val FALLBACK_MIME = "application/octet-stream"

    fun view(activity: Activity, uri: Uri, mimeType: String): Boolean {
        if (uri.scheme != "content") return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { FALLBACK_MIME })
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return start(activity, intent)
    }

    fun share(activity: Activity, uri: Uri, mimeType: String): Boolean {
        if (uri.scheme != "content") return false
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { FALLBACK_MIME }
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return start(activity, intent)
    }

    /** Shares several files at once; every URI gets its own one-shot read grant. */
    fun shareAll(activity: Activity, uris: List<Uri>, mimeType: String): Boolean {
        if (uris.isEmpty() || uris.any { it.scheme != "content" }) return false
        if (uris.size == 1) return share(activity, uris[0], mimeType)
        val clip = ClipData.newRawUri(null, uris[0])
        for (uri in uris.drop(1)) clip.addItem(ClipData.Item(uri))
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mimeType.ifBlank { FALLBACK_MIME }
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return start(activity, intent)
    }

    private fun start(activity: Activity, intent: Intent): Boolean = try {
        activity.startActivity(Intent.createChooser(intent, null))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
