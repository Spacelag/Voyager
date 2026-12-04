package com.voyagerfiles.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.voyagerfiles.R
import com.voyagerfiles.data.index.CategoryScanStatus
import com.voyagerfiles.data.model.FileItem
import com.voyagerfiles.data.recents.RecentPeriod
import com.voyagerfiles.data.recents.recentPeriod
import com.voyagerfiles.ui.components.DeleteChoiceDialog
import com.voyagerfiles.ui.components.DeleteChoiceDialogModel
import com.voyagerfiles.ui.components.FileListItem
import com.voyagerfiles.ui.text.resolve
import com.voyagerfiles.util.FileUtils
import com.voyagerfiles.viewmodel.DeleteMode
import com.voyagerfiles.viewmodel.FileBrowserViewModel
import com.voyagerfiles.viewmodel.OperationState
import com.voyagerfiles.viewmodel.RecentFilesViewModel
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentFilesScreen(
    browser: FileBrowserViewModel,
    showHidden: Boolean,
    hasAllFilesAccess: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onNavigateBack: () -> Unit,
    onOpenFolder: (String) -> Unit,
    recentViewModel: RecentFilesViewModel = viewModel(),
) {
    val state by recentViewModel.state.collectAsState()
    val operation by browser.operationState.collectAsState()
    val operationResult by browser.lastOperationResult.collectAsState()
    val message by browser.snackbarMessage.collectAsState()
    val lifecycle = LocalLifecycleOwner.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var deleteFiles by remember { mutableStateOf(emptyList<FileItem>()) }
    val busy = operation is OperationState.Running
    val refresh = {
        selected = emptySet()
        deleteFiles = emptyList()
        recentViewModel.refresh(showHidden, hasAllFilesAccess)
    }
    DisposableEffect(lifecycle, showHidden, hasAllFilesAccess) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> refresh()
                Lifecycle.Event.ON_STOP -> recentViewModel.cancel()
                else -> Unit
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        if (lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !hasAllFilesAccess) refresh()
        onDispose { lifecycle.lifecycle.removeObserver(observer); recentViewModel.cancel() }
    }
    LaunchedEffect(operationResult) {
        if (operationResult != null && lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) refresh()
    }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it.resolve(context.resources)); browser.clearSnackbar() }
    }
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }

    fun validated(files: List<FileItem>, action: () -> Unit) {
        scope.launch(Dispatchers.Main.immediate) {
            if (recentViewModel.validate(files)) action()
            else {
                refresh()
                snackbar.showSnackbar(context.getString(R.string.category_stale_file))
            }
        }
    }
    val selectedFiles = state.files.filter { it.path in selected }
    fun toggle(file: FileItem) { selected = if (file.path in selected) selected - file.path else selected + file.path }
    fun remove(mode: DeleteMode) {
        val files = deleteFiles
        deleteFiles = emptyList()
        validated(files) {
            browser.deletePaths(files.map { it.path }, mode, localFiles = true)
            selected = emptySet()
        }
    }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val grouped = remember(state.files, today, zone) { state.files.groupBy { recentPeriod(it.lastModified, today, zone) } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (selected.isEmpty()) stringResource(R.string.recents_title) else pluralStringResource(R.plurals.items_selected, selected.size, selected.size)) },
                navigationIcon = {
                    IconButton(onClick = { if (selected.isEmpty()) onNavigateBack() else selected = emptySet() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.content_desc_back))
                    }
                },
                actions = {
                    if (selected.isNotEmpty()) {
                        IconButton(enabled = !busy, onClick = {
                            validated(selectedFiles) { browser.copyToClipboard(selectedFiles.map { it.path }, localFiles = true); selected = emptySet() }
                        }) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.action_copy)) }
                        IconButton(enabled = !busy, onClick = {
                            validated(selectedFiles) { browser.cutToClipboard(selectedFiles.map { it.path }, localFiles = true); selected = emptySet() }
                        }) { Icon(Icons.Filled.ContentCut, stringResource(R.string.action_cut)) }
                        IconButton(enabled = !busy, onClick = {
                            validated(selectedFiles) {
                                FileUtils.shareFiles(context, selectedFiles).onFailure {
                                    scope.launch(Dispatchers.Main.immediate) { snackbar.showSnackbar(context.getString(R.string.browser_share_failed)) }
                                }
                            }
                        }) { Icon(Icons.Filled.Share, stringResource(R.string.action_share)) }
                        IconButton(enabled = !busy, onClick = { deleteFiles = selectedFiles }) {
                            Icon(Icons.Filled.Delete, stringResource(R.string.action_delete))
                        }
                    } else {
                        IconButton(onClick = refresh) { Icon(Icons.Filled.Refresh, stringResource(R.string.content_desc_refresh)) }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("recent-files-results")) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.recents_scope), style = MaterialTheme.typography.bodySmall)
                    if (state.status != CategoryScanStatus.COMPLETE) Text(stringResource(state.status.labelRes))
                    if (state.status == CategoryScanStatus.DENIED) {
                        TextButton(onClick = onRequestAllFilesAccess) { Text(stringResource(R.string.permission_grant_full_access)) }
                    }
                    if (state.status == CategoryScanStatus.SCANNING || busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (!busy) TextButton(onClick = recentViewModel::cancel) { Text(stringResource(R.string.action_cancel)) }
                    } else if (state.status == CategoryScanStatus.COMPLETE && state.files.isEmpty()) {
                        Text(stringResource(R.string.recents_empty))
                    }
                }
            }
            RecentPeriod.entries.forEach { period ->
                grouped[period]?.let { files ->
                    item(key = period.name) {
                        val label = when (period) {
                            RecentPeriod.TODAY -> R.string.recents_today
                            RecentPeriod.YESTERDAY -> R.string.recents_yesterday
                            RecentPeriod.THIS_WEEK -> R.string.recents_this_week
                            RecentPeriod.OLDER -> R.string.recents_older
                        }
                        Text(stringResource(label), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleSmall)
                    }
                    items(files, key = { it.path }) { file ->
                        FileListItem(file, file.path in selected, selected.isNotEmpty(), onClick = {
                            if (selected.isNotEmpty()) toggle(file)
                            else validated(listOf(file)) {
                                FileUtils.openFile(context, file).onFailure {
                                    scope.launch(Dispatchers.Main.immediate) { snackbar.showSnackbar(context.getString(R.string.browser_file_open_failed)) }
                                }
                            }
                        }, onLongClick = { toggle(file) }, trailingContent = if (selected.isEmpty()) {
                            {
                                IconButton(enabled = !busy, onClick = {
                                    validated(listOf(file)) { File(file.path).parent?.let(onOpenFolder) }
                                }) { Icon(Icons.Filled.FolderOpen, stringResource(R.string.content_desc_open_location_named, file.path)) }
                            }
                        } else null)
                    }
                }
            }
        }
    }
    if (deleteFiles.isNotEmpty()) {
        DeleteChoiceDialog(DeleteChoiceDialogModel.local(deleteFiles.size, deleteFiles.first().name),
            onDismiss = { deleteFiles = emptyList() },
            onMoveToTrash = { remove(DeleteMode.TRASH) }, onDeletePermanently = { remove(DeleteMode.PERMANENT) })
    }
}
