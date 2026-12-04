package com.voyagerfiles.data.analysis

import com.voyagerfiles.data.model.FileItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StorageAnalysisTest {
    @Test fun categoriesAreDisjointAndDirectoryTotalsIncludeNestedFiles() = runBlocking {
        val result = summarizeStorage(listOf(
            FileItem("a", "/shared/a", true),
            FileItem("nested", "/shared/a/nested", true),
            FileItem("empty", "/shared/empty", true),
            FileItem("photo.JPG", "/shared/a/photo.JPG", false, 40),
            FileItem("video.mp4", "/shared/a/nested/video.mp4", false, 80),
            FileItem("notes.txt", "/shared/notes.txt", false, 10),
            FileItem("payload.bin", "/shared/payload.bin", false, 5),
            FileItem("backup.zip", "/shared/backup.zip", false, 20),
        ))
        assertEquals(155L, result.sharedBytes)
        assertEquals(5, result.categories.values.sumOf { it.size })
        assertEquals(155L, result.categories.values.flatten().sumOf { it.size })
        assertEquals(listOf(80L, 40L, 20L, 10L, 5L), result.files.map { it.size })
        assertEquals(120L, result.directories.first { it.path == "/shared/a" }.size)
        assertEquals(80L, result.directories.first { it.path == "/shared/a/nested" }.size)
        assertEquals(0L, result.directories.first { it.path == "/shared/empty" }.size)
        assertEquals("payload.bin", result.categories.getValue(AnalysisCategory.OTHER).single().name)
        assertEquals("backup.zip", result.categories.getValue(AnalysisCategory.ARCHIVES).single().name)
    }

    @Test fun emptySnapshotDoesNotInventUsedStorage() = runBlocking {
        val result = summarizeStorage(emptyList())
        assertEquals(0L, result.sharedBytes)
        assertTrue(result.files.isEmpty())
        assertTrue(result.directories.isEmpty())
    }
}
