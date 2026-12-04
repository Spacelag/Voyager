package com.voyagerfiles.data.analysis

import com.voyagerfiles.R
import com.voyagerfiles.data.model.FileItem
import com.voyagerfiles.data.model.FileTypeFilter
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class AnalysisCategory(val filter: FileTypeFilter?, val labelRes: Int) {
    IMAGES(FileTypeFilter.IMAGES, R.string.filter_images),
    VIDEOS(FileTypeFilter.VIDEOS, R.string.filter_videos),
    AUDIO(FileTypeFilter.AUDIO, R.string.filter_audio),
    DOCUMENTS(FileTypeFilter.DOCUMENTS, R.string.filter_documents),
    ARCHIVES(FileTypeFilter.ARCHIVES, R.string.filter_archives),
    APPS(FileTypeFilter.APPS, R.string.filter_apps),
    OTHER(null, R.string.analysis_other),
}

data class StorageAnalysis(
    val files: List<FileItem> = emptyList(),
    val directories: List<FileItem> = emptyList(),
    val categories: Map<AnalysisCategory, List<FileItem>> = emptyMap(),
) {
    val sharedBytes: Long = files.sumOf { it.size }
}

/** Directory sizes include descendants; nested totals overlap and must never be added together. */
suspend fun summarizeStorage(entries: List<FileItem>): StorageAnalysis {
    val directories = entries.filter { it.isDirectory }.associateBy { it.path }
    val sizes = mutableMapOf<String, Long>()
    val categories = linkedMapOf<AnalysisCategory, MutableList<FileItem>>()
    val files = entries.filterNot { it.isDirectory }.sortedWith(compareByDescending<FileItem> { it.size }.thenBy { it.path })
    for (file in files) {
        currentCoroutineContext().ensureActive()
        val category = AnalysisCategory.entries.first { it.filter?.matches(file) ?: true }
        categories.getOrPut(category) { mutableListOf() }.add(file)
        var parent = File(file.path).parentFile
        while (parent != null && parent.path in directories) {
            sizes[parent.path] = (sizes[parent.path] ?: 0) + file.size
            parent = parent.parentFile
        }
    }
    return StorageAnalysis(files, directories.values.map { it.copy(size = sizes[it.path] ?: 0) }
        .sortedWith(compareByDescending<FileItem> { it.size }.thenBy { it.path }), categories)
}
