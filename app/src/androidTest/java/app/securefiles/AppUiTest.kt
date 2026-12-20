// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource

/**
 * Runs the real app on an emulator. The second test drives the direct file
 * backend end to end on a real Android file system: create, trash, restore.
 */
@OptIn(ExperimentalTestApi::class)
class AppUiTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun shell(command: String) {
        val pfd = instrumentation.uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    /** Grants what a user would grant by hand, before the activity starts. */
    @get:Rule(order = 0)
    val grants = object : ExternalResource() {
        override fun before() {
            val pkg = context.packageName
            shell("appops set --uid $pkg MANAGE_EXTERNAL_STORAGE allow")
            shell("pm grant $pkg android.permission.POST_NOTIFICATIONS")
            shell("rm -rf /sdcard/$FOLDER /sdcard/.SecureFilesTrash")
        }

        override fun after() {
            shell("rm -rf /sdcard/$FOLDER /sdcard/.SecureFilesTrash")
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int) = context.getString(id)

    private fun awaitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT)

    @Test
    fun startPageAndSettingsRender() {
        compose.onNodeWithText(string(R.string.app_name)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.home_security_entry)).assertIsDisplayed()
        compose.onNodeWithTag("vault").assertIsDisplayed()

        // Settings open and show the security overview.
        compose.onNodeWithContentDescription(string(R.string.settings_title)).performClick()
        awaitText(string(R.string.posture_title))
        compose.onNodeWithText(string(R.string.posture_no_network)).assertIsDisplayed()

        // Back on the start page.
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("vault"), TIMEOUT)
    }

    @Test
    fun languageCanBeSwitchedInTheSettings() {
        compose.onNodeWithContentDescription(string(R.string.settings_title)).performClick()
        awaitText(string(R.string.posture_title))
        try {
            // Switch to German: the system restarts the activity in the new language.
            compose.onNodeWithTag("language-de").performScrollTo().performClick()
            awaitText("Einstellungen")
            // And back to English.
            compose.onNodeWithTag("language-en").performScrollTo().performClick()
            awaitText("Settings")
        } finally {
            shell("cmd locale set-app-locales ${context.packageName} --locales \"\"")
        }
    }

    @Test
    fun vaultRefusesToOpenWithoutScreenLock() {
        // The emulator has no screen lock, so there is nothing to bind the vault key to.
        compose.onNodeWithTag("vault").performClick()
        awaitText(string(R.string.vault_needs_lock))
    }

    @Test
    fun quickAccessOpensDownloads() {
        // The standard folders appear as shortcuts once all files access is granted.
        compose.waitUntilAtLeastOneExists(hasTestTag("quick-DOWNLOADS"), TIMEOUT)
        compose.onNodeWithTag("quick-DOWNLOADS").performClick()
        // We are inside the folder: its label is the title and the "new" button is there.
        awaitText(string(R.string.quick_downloads))
        compose.waitUntilAtLeastOneExists(
            androidx.compose.ui.test.hasContentDescription(string(R.string.action_new)),
            TIMEOUT,
        )
        // "Up" leads to the storage volume, not back to the start page.
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("entries"), TIMEOUT)
    }

    @Test
    fun createTrashAndRestoreFolderOnRealStorage() {
        // With all files access the internal storage appears as a volume card.
        compose.waitUntilAtLeastOneExists(hasTestTag("volume"), TIMEOUT)
        compose.onNodeWithTag("volume").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("entries"), TIMEOUT)

        // Create a folder.
        compose.onNodeWithContentDescription(string(R.string.action_new)).performClick()
        compose.onNodeWithText(string(R.string.new_folder)).performClick()
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput(FOLDER)
        compose.onNodeWithText(string(R.string.action_ok)).performClick()
        compose.waitUntilDoesNotExist(hasText(string(R.string.action_ok)), TIMEOUT)
        compose.onNodeWithTag("entries").performScrollToNode(hasText(FOLDER))
        compose.onNodeWithText(FOLDER).assertIsDisplayed()

        // Select it and move it to the trash.
        compose.onNodeWithText(FOLDER).performTouchInput { longClick() }
        compose.onNodeWithContentDescription(string(R.string.action_delete)).performClick()
        compose.onNodeWithText(string(R.string.action_move_to_trash)).performClick()
        compose.waitUntilDoesNotExist(hasText(FOLDER), TIMEOUT)

        // It is in the trash and can be restored.
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("trash"), TIMEOUT)
        compose.onNodeWithTag("trash").performClick()
        awaitText(FOLDER)
        compose.onNodeWithContentDescription(string(R.string.action_restore)).performClick()
        awaitText(string(R.string.trash_is_empty))

        // Back in the volume, the folder is there again.
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("volume"), TIMEOUT)
        compose.onNodeWithTag("volume").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("entries"), TIMEOUT)
        compose.onNodeWithTag("entries").performScrollToNode(hasText(FOLDER))
        compose.onNodeWithText(FOLDER).assertIsDisplayed()
    }

    private companion object {
        const val TIMEOUT = 15_000L
        const val FOLDER = "SecureFilesUiTest"
    }
}
