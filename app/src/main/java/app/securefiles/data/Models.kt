// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.data

import android.net.Uri
import android.provider.DocumentsContract.Document

/** Where an entry lives. Decides which backend handles it. */
sealed interface Volume {
    /** A directory tree granted through the system picker (Storage Access Framework). */
    data class Saf(val treeUri: Uri) : Volume

    /** A whole storage volume, reachable only with the opt-in "all files access". */
    data class Local(val rootPath: String) : Volume

    /** The encrypted vault in app-private storage. IDs are random on-disk names, never real names. */
    data object Vault : Volume
}

/** A well-known folder of the internal storage, offered as a shortcut on the start page. */
data class QuickFolder(
    val kind: Kind,
    val volume: Volume.Local,
    val volumeName: String,
    /** Canonical path of the folder; re-validated against the volume on every use. */
    val path: String,
) {
    enum class Kind { DOWNLOADS, DOCUMENTS, PICTURES, CAMERA, MUSIC, MOVIES }
}

/** One deleted entry waiting in the trash of a local volume. */
data class TrashItem(
    val volume: Volume.Local,
    /** Absolute path of the trash bucket directory holding this item. */
    val bucket: String,
    val name: String,
    val isDirectory: Boolean,
    val deletedAt: Long,
)

/** A browsable starting point shown on the home screen. */
data class RootEntry(
    val volume: Volume,
    val rootDocumentId: String,
    val name: String,
    /** Provider authority (SAF) or mount path (local), shown for transparency. */
    val detail: String,
    val writable: Boolean,
    /** Capacity and free space in bytes; -1 when unknown (always for SAF folders). */
    val totalBytes: Long = -1,
    val freeBytes: Long = -1,
)

/**
 * One file or directory.
 *
 * For SAF volumes every field originates from a DocumentsProvider, i.e. from
 * another app, and [documentId] is an opaque token. For local volumes
 * [documentId] is a canonical absolute path that is re-validated against the
 * volume root on every use (see PathGuard). In both cases names are untrusted.
 */
data class DocEntry(
    val volume: Volume,
    val documentId: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val lastModified: Long,
    val flags: Int,
) {
    val isDirectory: Boolean get() = mimeType == Document.MIME_TYPE_DIR
    val isVirtual: Boolean get() = flags and Document.FLAG_VIRTUAL_DOCUMENT != 0

    fun supports(flag: Int): Boolean = flags and flag != 0
}
