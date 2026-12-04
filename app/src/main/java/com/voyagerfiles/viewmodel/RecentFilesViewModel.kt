package com.voyagerfiles.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.voyagerfiles.data.index.CategoryIndexState
import com.voyagerfiles.data.index.CategoryScanStatus
import com.voyagerfiles.data.index.StorageCategoryIndex
import com.voyagerfiles.data.model.FileItem
import com.voyagerfiles.data.recents.loadRecentFiles
import com.voyagerfiles.util.FileUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RecentFilesViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(CategoryIndexState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    private fun hasPermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    fun refresh(showHidden: Boolean, accessGranted: Boolean) {
        job?.cancel()
        if (!accessGranted || !hasPermission()) {
            mutableState.value = CategoryIndexState(status = CategoryScanStatus.DENIED)
            return
        }
        mutableState.value = CategoryIndexState(status = CategoryScanStatus.SCANNING)
        job = viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val volumes = withContext(Dispatchers.IO) { FileUtils.getStorageVolumes(app) }
                mutableState.value = loadRecentFiles(app.contentResolver, volumes, showHidden, ::hasPermission)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = CategoryIndexState(status =
                    if (hasPermission()) CategoryScanStatus.FAILED else CategoryScanStatus.DENIED)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        if (state.value.status == CategoryScanStatus.SCANNING) {
            mutableState.value = state.value.copy(status = CategoryScanStatus.CANCELLED)
        }
    }

    suspend fun validate(files: List<FileItem>): Boolean = withContext(Dispatchers.IO) {
        val volumes = FileUtils.getStorageVolumes(getApplication())
        val index = StorageCategoryIndex()
        files.isNotEmpty() && files.all { index.isCurrent(it, volumes, ::hasPermission) }
    }
}
