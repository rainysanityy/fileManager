// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

/**
 * Validation of user-supplied and provider-supplied file names.
 *
 * Pure Kotlin on purpose (no Android imports) so that it is covered by plain
 * JVM unit tests.
 *
 * Threats addressed:
 *  * path traversal ("..", separators, NUL truncation),
 *  * extension spoofing through Unicode bidirectional controls
 *    ("invoice\u202Efdp.apk" renders as "invoiceapk.pdf"),
 *  * invisible characters that make two different names look identical,
 *  * names the underlying file systems reject or silently rewrite.
 */
object NameValidator {

    const val MAX_BYTES = 255

    enum class Problem { EMPTY, TOO_LONG, RESERVED, SEPARATOR, CONTROL, DECEPTIVE, FORBIDDEN_CHAR, EDGE_WHITESPACE }

    /** Characters rejected by FAT/exFAT and by Android's emulated storage. */
    private const val FORBIDDEN = "\"*:<>?|"

    private fun isDeceptive(c: Char): Boolean = when (c) {
        in '\u202A'..'\u202E', // LRE, RLE, PDF, LRO, RLO
        in '\u2066'..'\u2069', // LRI, RLI, FSI, PDI
        '\u200E', '\u200F', '\u061C', // LRM, RLM, ALM
        in '\u200B'..'\u200D', // zero-width space / joiners
        '\u2060', '\uFEFF', // word joiner, BOM
        -> true
        else -> false
    }

    /** Returns the first problem found, or null when [name] is safe to create. */
    fun check(name: String): Problem? {
        if (name.isEmpty() || name.isBlank()) return Problem.EMPTY
        if (name == "." || name == "..") return Problem.RESERVED
        if (name.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return Problem.TOO_LONG
        for (c in name) {
            when {
                c == '/' || c == '\\' -> return Problem.SEPARATOR
                c.isISOControl() -> return Problem.CONTROL
                isDeceptive(c) -> return Problem.DECEPTIVE
                c in FORBIDDEN -> return Problem.FORBIDDEN_CHAR
            }
        }
        if (name.first().isWhitespace() || name.last().isWhitespace() || name.last() == '.') {
            return Problem.EDGE_WHITESPACE
        }
        return null
    }

    fun isValid(name: String): Boolean = check(name) == null

    /** True when a provider-supplied name contains characters that can mislead the reader. */
    fun isDeceptive(name: String): Boolean = name.any { isDeceptive(it) || it.isISOControl() }

    /** Version of a provider-supplied name that is safe to render: tricks become visible. */
    fun displaySafe(name: String): String =
        if (!isDeceptive(name)) name
        else buildString(name.length) {
            for (c in name) append(if (isDeceptive(c) || c.isISOControl()) '\uFFFD' else c)
        }

    /**
     * Turns an untrusted name into one that passes [check]. Used when copying,
     * where the source name comes from a provider and must not be trusted.
     */
    fun sanitize(name: String): String {
        val cleaned = buildString(name.length) {
            for (c in name) {
                when {
                    c == '/' || c == '\\' || c in FORBIDDEN -> append('_')
                    c.isISOControl() || isDeceptive(c) -> Unit
                    else -> append(c)
                }
            }
        }
        var result = trimEdges(cleaned)
        // Trim on code point boundaries until the UTF-8 form fits.
        while (result.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            result = result.substring(0, result.offsetByCodePoints(result.length, -1))
        }
        result = trimEdges(result)
        return result.ifEmpty { "unnamed" }
    }

    /** Removes edge whitespace and trailing dots until neither is left. */
    private fun trimEdges(value: String): String {
        var current = value
        while (true) {
            val next = current.trim().trimEnd('.')
            if (next == current) return current
            current = next
        }
    }
}
