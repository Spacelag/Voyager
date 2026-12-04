package com.voyagerfiles.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.voyagerfiles.data.analysis.StorageAnalysis
import com.voyagerfiles.data.analysis.summarizeStorage
import com.voyagerfiles.data.index.CategoryIndexState
import com.voyagerfiles.data.index.CategoryScanStatus
import com.voyagerfiles.data.index.StorageCategoryIndex
import com.voyagerfiles.data.model.FileItem
import com.voyagerfiles.util.FileUtils
import com.voyagerfiles.util.StorageInfo
import com.voyagerfiles.util.StorageVolumeInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AnalyzedVolume(val volume: StorageVolumeInfo, val storage: StorageInfo)
data class StorageAnalysisState(
    val index: CategoryIndexState = CategoryIndexState(),
    val analysis: StorageAnalysis = StorageAnalysis(),
    val volumes: List<AnalyzedVolume> = emptyList(),
)

class StorageAnalysisViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(StorageAnalysisState())
    val state = mutableState.asStateFlow()
    private val index = StorageCategoryIndex()
    private var job: Job? = null

    fun hasPermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    fun refresh(showHidden: Boolean, accessGranted: Boolean) {
        job?.cancel()
        mutableState.value = StorageAnalysisState(index = CategoryIndexState(status =
            if (accessGranted && hasPermission()) CategoryScanStatus.SCANNING else CategoryScanStatus.DENIED))
        if (state.value.index.status == CategoryScanStatus.DENIED) return
        job = viewModelScope.launch {
            try {
                val volumes = withContext(Dispatchers.IO) { FileUtils.getStorageVolumes(getApplication()) }
                val usage = withContext(Dispatchers.IO) {
                    volumes.filter { it.isAvailable }.distinctBy { it.path }.map {
                        AnalyzedVolume(it, FileUtils.getStorageInfo(checkNotNull(it.path)))
                    }
                }
                mutableState.update { it.copy(volumes = usage) }
                index.scanAll(volumes, showHidden, ::hasPermission).collect { snapshot ->
                    // Progress emissions do not repeat sorting or aggregation.
                    val analysis = if (snapshot.status != CategoryScanStatus.SCANNING) {
                        withContext(Dispatchers.Default) { summarizeStorage(snapshot.files) }
                    } else StorageAnalysis()
                    if (hasPermission()) mutableState.update { it.copy(index = snapshot, analysis = analysis) }
                    else mutableState.value = StorageAnalysisState(index = CategoryIndexState(status = CategoryScanStatus.DENIED))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!hasPermission()) mutableState.value = StorageAnalysisState(index = CategoryIndexState(status = CategoryScanStatus.DENIED))
                else mutableState.update { it.copy(index = it.index.copy(status = CategoryScanStatus.FAILED)) }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        if (state.value.index.status == CategoryScanStatus.SCANNING) {
            mutableState.update { state ->
                state.copy(index = state.index.copy(status = CategoryScanStatus.CANCELLED, files = emptyList(),
                    coverage = state.index.coverage.map {
                        if (it.status in setOf(CategoryScanStatus.SCANNING, CategoryScanStatus.PENDING)) it.copy(status = CategoryScanStatus.CANCELLED) else it
                    }))
            }
        }
    }

    suspend fun validate(file: FileItem): Boolean = withContext(Dispatchers.IO) {
        index.isCurrent(file, FileUtils.getStorageVolumes(getApplication()), ::hasPermission)
    }
}
