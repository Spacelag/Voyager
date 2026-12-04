package com.voyagerfiles.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.voyagerfiles.R
import com.voyagerfiles.data.analysis.AnalysisCategory
import com.voyagerfiles.data.index.CategoryScanStatus
import com.voyagerfiles.data.model.FileItem
import com.voyagerfiles.ui.components.FileListItem
import com.voyagerfiles.util.FileUtils
import com.voyagerfiles.viewmodel.DuplicateViewModel
import com.voyagerfiles.viewmodel.FileBrowserViewModel
import com.voyagerfiles.viewmodel.StorageAnalysisViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageAnalysisScreen(
    browser: FileBrowserViewModel,
    showHidden: Boolean,
    hasAllFilesAccess: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onNavigateBack: () -> Unit,
    onOpenFolder: (String) -> Unit,
    analysisViewModel: StorageAnalysisViewModel = viewModel(),
    duplicates: DuplicateViewModel = viewModel(),
) {
    val state by analysisViewModel.state.collectAsState()
    val operationResult by browser.lastOperationResult.collectAsState()
    val duplicateState by duplicates.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var section by rememberSaveable { mutableStateOf("overview") }
    val listState = rememberLazyListState()
    val refresh = {
        duplicates.clearScan()
        analysisViewModel.refresh(showHidden, hasAllFilesAccess)
    }
    DisposableEffect(lifecycle, showHidden, hasAllFilesAccess) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> refresh()
                Lifecycle.Event.ON_STOP -> { analysisViewModel.cancel(); duplicates.cancelScan() }
                else -> Unit
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        if (lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !hasAllFilesAccess) refresh()
        onDispose { lifecycle.lifecycle.removeObserver(observer); analysisViewModel.cancel(); duplicates.cancelScan() }
    }
    LaunchedEffect(operationResult) {
        if (operationResult != null && lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) refresh()
    }
    val status = state.index.status
    val ready = status in setOf(CategoryScanStatus.COMPLETE, CategoryScanStatus.PARTIAL, CategoryScanStatus.LIMITED)
    LaunchedEffect(status, section, state.analysis) {
        if (section == "duplicates" && ready && duplicateState.result == null && !duplicateState.scanning) {
            duplicates.scanIndexed(state.analysis.files, analysisViewModel::hasPermission)
        }
    }
    LaunchedEffect(section) {
        listState.scrollToItem(0)
        if (section != "duplicates") duplicates.cancelScan()
    }
    BackHandler(section != "overview" && !duplicateState.removing) { section = "overview" }
    if (section == "duplicates" && ready) {
        DuplicatesScreen(stringResource(R.string.analysis_duplicate_scope), { section = "overview" }, duplicates,
            onScan = { duplicates.scanIndexed(state.analysis.files, analysisViewModel::hasPermission) })
        return
    }
    fun open(file: FileItem, containingFolder: Boolean = false) {
        scope.launch(Dispatchers.Main.immediate) {
            if (!analysisViewModel.validate(file)) {
                refresh()
                snackbar.showSnackbar(context.getString(R.string.category_stale_file))
            } else if (file.isDirectory) onOpenFolder(file.path)
            else if (containingFolder) File(file.path).parent?.let(onOpenFolder)
            else FileUtils.openFile(context, file).onFailure {
                snackbar.showSnackbar(context.getString(R.string.browser_file_open_failed))
            }
        }
    }
    val category = AnalysisCategory.entries.firstOrNull { it.name == section }
    val title = when (section) {
        "files" -> R.string.analysis_largest_files
        "directories" -> R.string.analysis_largest_directories
        else -> category?.labelRes ?: R.string.analysis_title
    }
    val files = when (section) {
        "files" -> state.analysis.files
        "directories" -> state.analysis.directories
        else -> category?.let { state.analysis.categories[it].orEmpty() }.orEmpty()
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(title)) }, navigationIcon = {
            IconButton(onClick = { if (section == "overview") onNavigateBack() else section = "overview" }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.content_desc_back))
            }
        }, actions = {
            IconButton(onClick = refresh) { Icon(Icons.Filled.Refresh, stringResource(R.string.content_desc_refresh)) }
        })
    }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("storage-analysis-results"), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "scope") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.analysis_scope), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(if (showHidden) R.string.category_hidden_included else R.string.category_hidden_excluded), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(status.labelRes), style = MaterialTheme.typography.labelLarge)
                    if (status == CategoryScanStatus.DENIED) {
                        TextButton(onClick = onRequestAllFilesAccess) { Text(stringResource(R.string.permission_grant_full_access)) }
                    }
                    if (status == CategoryScanStatus.SCANNING) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        TextButton(onClick = analysisViewModel::cancel) { Text(stringResource(R.string.action_cancel)) }
                    }
                    if (status == CategoryScanStatus.CANCELLED || status == CategoryScanStatus.FAILED) {
                        TextButton(onClick = refresh) { Text(stringResource(R.string.content_desc_refresh)) }
                    }
                    if (section == "directories") Text(stringResource(R.string.analysis_directory_scope), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (section == "overview") {
                items(state.volumes, key = { "volume:${it.volume.path}" }) { volume ->
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(volume.volume.description, style = MaterialTheme.typography.titleMedium)
                            volume.volume.statusLabelRes?.let { Text(stringResource(it), style = MaterialTheme.typography.labelSmall) }
                            if (volume.storage.total > 0) {
                                Text(stringResource(R.string.analysis_total, FileItem.formatFileSize(volume.storage.total)))
                                LinearProgressIndicator(progress = { volume.storage.usedPercentage.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                Text(stringResource(R.string.analysis_used_available, FileItem.formatFileSize(volume.storage.used),
                                    FileItem.formatFileSize(volume.storage.available)), style = MaterialTheme.typography.bodySmall)
                            } else Text(stringResource(R.string.storage_unavailable))
                        }
                    }
                }
                if (ready) {
                    item(key = "breakdown") {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(R.string.analysis_shared_files, FileItem.formatFileSize(state.analysis.sharedBytes)), style = MaterialTheme.typography.titleMedium)
                            StorageCategoryBar(state.analysis.categories.mapValues { (_, files) -> files.sumOf { it.size } })
                        }
                    }
                    AnalysisCategory.entries.forEach { category ->
                        val entries = state.analysis.categories[category].orEmpty()
                        item(key = category.name) {
                            AnalysisLink(stringResource(category.labelRes),
                                pluralStringResource(R.plurals.analysis_category_size, entries.size, entries.size, FileItem.formatFileSize(entries.sumOf { it.size })),
                                analysisColors()[category.ordinal]) { section = category.name }
                        }
                    }
                    item(key = "largest-files") { AnalysisLink(stringResource(R.string.analysis_largest_files)) { section = "files" } }
                    item(key = "largest-directories") { AnalysisLink(stringResource(R.string.analysis_largest_directories)) { section = "directories" } }
                    item(key = "duplicates") { AnalysisLink(stringResource(R.string.duplicates_title)) { section = "duplicates" } }
                    if (state.analysis.files.isEmpty()) item(key = "empty") { Text(stringResource(R.string.analysis_empty), Modifier.padding(16.dp)) }
                }
                items(state.index.coverage, key = { "coverage:${it.volume.description}:${it.volume.path}" }) { coverage ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("${coverage.volume.description}: ${stringResource(coverage.status.labelRes)}", style = MaterialTheme.typography.labelLarge)
                        Text(stringResource(R.string.category_coverage_counts, coverage.filesExamined, coverage.inaccessibleEntries, coverage.skippedEntries),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (ready) item(key = "limits") { Text(stringResource(R.string.analysis_limits), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall) }
            } else if (ready) {
                if (files.isEmpty()) item { Text(stringResource(R.string.analysis_empty), Modifier.padding(16.dp)) }
                items(files, key = { it.path }) { file ->
                    Column {
                        FileListItem(file, false, false, onClick = { open(file) }, onLongClick = { open(file, true) }, trailingContent = {
                            IconButton(onClick = { open(file, true) }) { Icon(Icons.Filled.FolderOpen, stringResource(R.string.content_desc_open_location_named, file.path)) }
                        })
                        if (file.isDirectory) Text(file.formattedSize, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge)
                        Text(file.path, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalysisLink(title: String, subtitle: String? = null, color: Color? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (color != null) Box(Modifier.padding(end = 12.dp).size(12.dp).clip(RoundedCornerShape(6.dp)).background(color))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
    }
}

@Composable
private fun StorageCategoryBar(sizes: Map<AnalysisCategory, Long>) {
    val colors = analysisColors()
    val total = sizes.values.sum()
    val labels = AnalysisCategory.entries.map { stringResource(it.labelRes) }
    val description = AnalysisCategory.entries.mapIndexed { index, category ->
        "${labels[index]}: ${FileItem.formatFileSize(sizes[category] ?: 0)}"
    }.joinToString()
    Row(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
        .semantics { contentDescription = description }) {
        if (total > 0) AnalysisCategory.entries.forEachIndexed { index, category ->
            val size = sizes[category] ?: 0
            if (size > 0) Box(Modifier.weight((size.toDouble() / total).toFloat().coerceAtLeast(0.000001f)).height(16.dp).background(colors[index]))
        }
    }
}

@Composable
private fun analysisColors(): List<Color> {
    val scheme = MaterialTheme.colorScheme
    return listOf(scheme.primary, scheme.secondary, scheme.tertiary, scheme.primaryContainer,
        scheme.secondaryContainer, scheme.tertiaryContainer, scheme.outline)
}
