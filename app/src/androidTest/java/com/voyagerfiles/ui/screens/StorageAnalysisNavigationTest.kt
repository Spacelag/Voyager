package com.voyagerfiles.ui.screens

import android.os.Environment
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.voyagerfiles.app.MainActivity
import com.voyagerfiles.app.VoyagerApp
import com.voyagerfiles.data.local.PreferencesManager
import com.voyagerfiles.data.model.HomeLayout
import com.voyagerfiles.data.model.HomeSection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class StorageAnalysisNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun analysisNavigatesToFoldersAndDuplicateRemovalRefreshesTheSnapshot() {
        assumeTrue(Environment.isExternalStorageManager())
        val id = UUID.randomUUID().toString()
        val root = File(Environment.getExternalStorageDirectory(), "VoyagerAnalysisUI-$id").apply { mkdirs() }
        val a = root.resolve("analysis-original-$id.txt").apply { writeText("duplicate fixture $id") }
        val b = root.resolve("analysis-copy-$id.txt").apply { writeText(a.readText()) }
        val browser = (compose.activity.application as VoyagerApp).browserViewModel
        val preferences = PreferencesManager(compose.activity)
        val previousLayout = runBlocking { preferences.homeLayout.first() }
        try {
            runBlocking {
                preferences.setHomeLayout(
                    HomeLayout.fromPersisted("STORAGE_ANALYSIS,${previousLayout.persistedOrder}", previousLayout.persistedHidden)
                        .withVisibility(HomeSection.STORAGE_ANALYSIS, visible = true),
                )
            }
            compose.waitUntil(10_000) { browser.homeLayout.value?.visibleSections?.firstOrNull() == HomeSection.STORAGE_ANALYSIS }
            compose.onNodeWithText("Storage analysis").assertIsDisplayed()
            compose.runOnIdle { browser.setHomeSectionVisible(HomeSection.STORAGE_ANALYSIS, false) }
            compose.waitUntil(10_000) { HomeSection.STORAGE_ANALYSIS in browser.homeLayout.value!!.hiddenSections }
            compose.onNodeWithText("Storage analysis").assertDoesNotExist()
            compose.runOnIdle { browser.setHomeSectionVisible(HomeSection.STORAGE_ANALYSIS, true) }
            compose.waitUntil(10_000) { HomeSection.STORAGE_ANALYSIS in browser.homeLayout.value!!.visibleSections }
            compose.onNodeWithText("Storage analysis").performScrollTo().performClick()
            compose.waitUntil(30_000) {
                compose.onAllNodesWithText("Partial coverage").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText("Scan complete").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("storage-analysis-results").performScrollToNode(hasText("Largest files"))
            compose.onNodeWithText("Largest files").performClick()
            compose.onNodeWithTag("storage-analysis-results").performScrollToNode(hasText(a.name))
            compose.onNodeWithContentDescription("Open folder for ${a.canonicalPath}").performClick()
            compose.waitUntil(10_000) { browser.browseState.value.currentPath == root.canonicalPath && !browser.browseState.value.isLoading }
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitUntil(30_000) {
                compose.onAllNodesWithText("Partial coverage").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText("Scan complete").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("storage-analysis-results").performScrollToNode(hasText("Find duplicates"))
            compose.onNodeWithText("Find duplicates").performClick()
            compose.waitUntil(30_000) {
                compose.onAllNodesWithText("Keep at least one copy in each group. Nothing is selected automatically.").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("duplicate-results").performScrollToNode(hasText(b.name))
            compose.onNodeWithText(b.name).performClick()
            compose.onNodeWithTag("duplicate-results").performScrollToNode(hasText("Remove selected (1)"))
            compose.onNodeWithText("Remove selected (1)").performClick()
            assertTrue(b.exists())
            compose.onNodeWithText("Delete permanently").performClick()
            compose.waitUntil(10_000) { !b.exists() }
            assertTrue(a.exists())
            compose.waitUntil(30_000) { compose.onAllNodesWithText(b.name).fetchSemanticsNodes().isEmpty() }
        } finally {
            runBlocking { preferences.setHomeLayout(previousLayout) }
            root.deleteRecursively()
        }
    }
}
