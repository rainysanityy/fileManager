package app.securefiles.security

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import app.securefiles.data.DocEntry

/**
 * Handing a document to another app.
 *
 * Rules: content:// URIs only (never file://), a one-shot READ grant for that
 * single document (never WRITE, never persistable, never the tree), and always
 * the system chooser so the user sees which app receives the file.
 */
object SafeIntents {

    private const val FALLBACK_MIME = "application/octet-stream"

    fun view(activity: Activity, entry: DocEntry): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(entry.uri, entry.mimeType.ifBlank { FALLBACK_MIME })
            clipData = ClipData.newRawUri(null, entry.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return start(activity, intent)
    }

    fun share(activity: Activity, entry: DocEntry): Boolean {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = entry.mimeType.ifBlank { FALLBACK_MIME }
            putExtra(Intent.EXTRA_STREAM, entry.uri)
            clipData = ClipData.newRawUri(null, entry.uri)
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
