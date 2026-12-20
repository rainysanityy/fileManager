// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

class PathGuardTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun assertRejected(block: () -> Unit) {
        try {
            block()
            fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
    }

    @Test
    fun acceptsRootAndDescendants() {
        val root = temp.newFolder("volume")
        val nested = File(root, "a/b").apply { mkdirs() }
        assertEquals(root.canonicalFile, PathGuard.confine(root, root.path))
        assertEquals(nested.canonicalFile, PathGuard.confine(root, nested.path))
    }

    @Test
    fun rejectsTraversalAndSiblings() {
        val root = temp.newFolder("volume")
        val sibling = temp.newFolder("volume-other")
        assertRejected { PathGuard.confine(root, File(root, "../volume-other").path) }
        // A sibling whose name merely starts with the root name must not pass.
        assertRejected { PathGuard.confine(root, sibling.path) }
        assertRejected { PathGuard.confine(root, "/") }
        assertRejected { PathGuard.confine(root, "") }
        assertRejected { PathGuard.confine(root, root.path + "/a\u0000b") }
    }

    @Test
    fun rejectsSymlinkEscapingTheVolume() {
        val root = temp.newFolder("volume")
        val outside = temp.newFolder("outside")
        val link = File(root, "link")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        assertRejected { PathGuard.confine(root, link.path) }
        assertRejected { PathGuard.confine(root, File(link, "x").path) }
    }

    @Test
    fun childRequiresValidName() {
        val root = temp.newFolder("volume")
        assertEquals(File(root, "ok.txt"), PathGuard.child(root, "ok.txt"))
        assertRejected { PathGuard.child(root, "..") }
        assertRejected { PathGuard.child(root, "a/b") }
    }

    @Test
    fun numberedKeepsExtensionAndStaysValid() {
        assertEquals("report (2).pdf", PathGuard.numbered("report.pdf", 2))
        assertEquals("folder (1)", PathGuard.numbered("folder", 1))
        assertEquals(".hidden (1)", PathGuard.numbered(".hidden", 1))
        assertNull(NameValidator.check(PathGuard.numbered("a".repeat(255), 7)))
    }
}
