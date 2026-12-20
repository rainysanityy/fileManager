// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import java.io.File
import java.io.IOException

/**
 * Path confinement for the direct file backend.
 *
 * With "all files access" the app handles real paths, so every path is
 * canonicalised (symlinks and ".." resolved) and must then lie inside the
 * storage volume it claims to belong to. Pure JVM code, unit tested.
 */
object PathGuard {

    /** Returns the canonical file for [path] if it is [root] or inside it; throws otherwise. */
    fun confine(root: File, path: String): File {
        if (path.isEmpty() || path.indexOf('\u0000') >= 0) throw IOException("invalid path")
        val rootPath = root.canonicalPath
        val candidate = File(path).canonicalFile
        val prefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
        if (candidate.path != rootPath && !candidate.path.startsWith(prefix)) {
            throw IOException("path escapes its volume")
        }
        return candidate
    }

    /** Builds a child of [parent] from a single validated name component. */
    fun child(parent: File, name: String): File {
        if (!NameValidator.isValid(name)) throw IOException("invalid name")
        return File(parent, name)
    }

    /** "report.pdf", 2 -> "report (2).pdf". Used to avoid ever overwriting an existing entry. */
    fun numbered(name: String, attempt: Int): String {
        val dot = name.lastIndexOf('.')
        val candidate = if (dot > 0) {
            name.substring(0, dot) + " ($attempt)" + name.substring(dot)
        } else {
            "$name ($attempt)"
        }
        return NameValidator.sanitize(candidate)
    }
}
