// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

/**
 * Recognises a file's real type from its first bytes and compares it with what
 * the extension claims. Catches "invoice.pdf" that is actually a program or an
 * archive. Pure JVM code, unit tested.
 */
object TypeSniffer {

    /** Number of leading bytes [detect] wants to see. */
    const val HEAD_SIZE = 32

    enum class Kind(val label: String) {
        PDF("PDF"),
        ZIP("ZIP"),
        PNG("PNG"),
        JPEG("JPEG"),
        GIF("GIF"),
        WEBP("WebP"),
        MP4("MP4/HEIF"),
        GZIP("GZIP"),
        RAR("RAR"),
        SEVEN_ZIP("7z"),
        ELF("ELF"),
        DEX("DEX"),
        WINDOWS_EXE("EXE"),
    }

    private val EXECUTABLE = setOf(Kind.ELF, Kind.DEX, Kind.WINDOWS_EXE)

    private val EXPECTED: Map<String, Kind> = buildMap {
        for (e in listOf(
            "zip", "apk", "apks", "apkm", "xapk", "aab", "jar", "docx", "xlsx", "pptx",
            "odt", "ods", "odp", "epub", "cbz", "kmz",
        )) put(e, Kind.ZIP)
        put("pdf", Kind.PDF)
        put("png", Kind.PNG)
        for (e in listOf("jpg", "jpeg", "jpe")) put(e, Kind.JPEG)
        put("gif", Kind.GIF)
        put("webp", Kind.WEBP)
        for (e in listOf("mp4", "m4v", "m4a", "mov", "3gp", "heic", "heif", "avif")) put(e, Kind.MP4)
        for (e in listOf("gz", "tgz")) put(e, Kind.GZIP)
        put("rar", Kind.RAR)
        put("7z", Kind.SEVEN_ZIP)
        put("so", Kind.ELF)
        put("dex", Kind.DEX)
        for (e in listOf("exe", "dll")) put(e, Kind.WINDOWS_EXE)
    }

    val PACKAGE_EXTENSIONS = setOf("apk", "apks", "apkm", "xapk")

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase()

    private fun ByteArray.startsWith(vararg bytes: Int, at: Int = 0): Boolean {
        if (size < at + bytes.size) return false
        for (i in bytes.indices) if ((this[at + i].toInt() and 0xFF) != bytes[i]) return false
        return true
    }

    fun detect(head: ByteArray): Kind? = when {
        head.startsWith(0x25, 0x50, 0x44, 0x46) -> Kind.PDF
        head.startsWith(0x50, 0x4B, 0x03, 0x04) ||
            head.startsWith(0x50, 0x4B, 0x05, 0x06) ||
            head.startsWith(0x50, 0x4B, 0x07, 0x08) -> Kind.ZIP
        head.startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> Kind.PNG
        head.startsWith(0xFF, 0xD8, 0xFF) -> Kind.JPEG
        head.startsWith(0x47, 0x49, 0x46, 0x38) -> Kind.GIF
        head.startsWith(0x52, 0x49, 0x46, 0x46) && head.startsWith(0x57, 0x45, 0x42, 0x50, at = 8) -> Kind.WEBP
        head.startsWith(0x66, 0x74, 0x79, 0x70, at = 4) -> Kind.MP4
        head.startsWith(0x1F, 0x8B) -> Kind.GZIP
        head.startsWith(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07) -> Kind.RAR
        head.startsWith(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> Kind.SEVEN_ZIP
        head.startsWith(0x7F, 0x45, 0x4C, 0x46) -> Kind.ELF
        head.startsWith(0x64, 0x65, 0x78, 0x0A) -> Kind.DEX
        head.startsWith(0x4D, 0x5A) -> Kind.WINDOWS_EXE
        else -> null
    }

    /**
     * True when the content was positively identified as something other than
     * what the extension promises, or as a program hiding behind any other name.
     * Unrecognised content is never flagged, to keep false alarms out.
     */
    fun isMismatch(name: String, kind: Kind?): Boolean {
        if (kind == null) return false
        val expected = EXPECTED[extension(name)]
        if (expected != null) return expected != kind
        return kind in EXECUTABLE
    }
}
