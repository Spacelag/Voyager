package com.voyagerfiles.ui.screens

import android.media.MediaScannerConnection
import android.os.Environment
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import com.voyagerfiles.app.MainActivity
import com.voyagerfiles.app.VoyagerApp
import com.voyagerfiles.data.local.PreferencesManager
import com.voyagerfiles.data.model.HomeLayout
import com.voyagerfiles.data.model.HomeSection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class RecentFilesNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun recentSelectionUsesClipboardAndDeleteAndFolderNavigationReturnsToRecents() {
        assumeTrue(Environment.isExternalStorageManager())
        val root = File(Environment.getExternalStorageDirectory(), "VoyagerRecentUI-${UUID.randomUUID()}").apply { mkdirs() }
        val file = root.resolve("recent-${UUID.randomUUID()}.txt").apply { writeText("recent fixture") }
        val browser = (compose.activity.application as VoyagerApp).browserViewModel
        val preferences = PreferencesManager(compose.activity)
        val previousLayout = runBlocking { preferences.homeLayout.first() }
        try {
            runBlocking {
                preferences.setHomeLayout(
                    HomeLayout.fromPersisted("RECENT_FILES,${previousLayout.persistedOrder}", previousLayout.persistedHidden)
                        .withVisibility(HomeSection.RECENT_FILES, visible = true),
                )
            }
            compose.waitUntil(10_000) { browser.homeLayout.value?.visibleSections?.firstOrNull() == HomeSection.RECENT_FILES }
            compose.onNodeWithText("Recent files").assertIsDisplayed()
            compose.runOnIdle { browser.setHomeSectionVisible(HomeSection.RECENT_FILES, false) }
            compose.waitUntil(10_000) { HomeSection.RECENT_FILES in browser.homeLayout.value!!.hiddenSections }
            compose.onNodeWithText("Recent files").assertDoesNotExist()
            compose.runOnIdle { browser.setHomeSectionVisible(HomeSection.RECENT_FILES, true) }
            compose.waitUntil(10_000) { HomeSection.RECENT_FILES in browser.homeLayout.value!!.visibleSections }
            val indexed = CountDownLatch(1)
            MediaScannerConnection.scanFile(compose.activity, arrayOf(file.path), null) { _, _ -> indexed.countDown() }
            assertTrue(indexed.await(30, TimeUnit.SECONDS))
            compose.onNodeWithText("Recent files").performScrollTo().performClick()
            compose.waitUntil(30_000) { compose.onAllNodesWithText(file.name).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Today").assertIsDisplayed()
            compose.onNodeWithText(file.name).performTouchInput { longClick() }
            compose.onNodeWithContentDescription("Copy").performClick()
            compose.waitUntil(10_000) { browser.clipboardPaths.value == listOf(file.canonicalPath) }
            compose.onNodeWithContentDescription("Open folder for ${file.canonicalPath}").performClick()
            compose.waitUntil(10_000) { browser.browseState.value.currentPath == root.canonicalPath && !browser.browseState.value.isLoading }
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("recent-files-results").performScrollToNode(hasText(file.name))
            compose.onNodeWithText(file.name).performTouchInput { longClick() }
            compose.onNodeWithContentDescription("Delete").performClick()
            assertTrue(file.exists())
            compose.onNodeWithText("Delete permanently").performClick()
            compose.waitUntil(10_000) { !file.exists() }
            compose.waitUntil(30_000) { compose.onAllNodesWithText(file.name).fetchSemanticsNodes().isEmpty() }
        } finally {
            runBlocking { preferences.setHomeLayout(previousLayout) }
            compose.waitForIdle()
            compose.runOnIdle { browser.clearClipboard() }
            root.deleteRecursively()
            MediaScannerConnection.scanFile(compose.activity, arrayOf(file.path), null, null)
        }
    }
}
