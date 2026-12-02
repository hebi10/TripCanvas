package com.hebi.tripcanvas.wallpaper

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class WallpaperExportStatus { Idle, Saving, Saved, Failed }

internal data class WallpaperExportState(
    val status: WallpaperExportStatus = WallpaperExportStatus.Idle,
    val spec: WallpaperImageSpec? = null
)

internal class WallpaperExportViewModel : ViewModel() {
    var state by mutableStateOf(WallpaperExportState())
        private set

    fun pickerOpened() {
        state = WallpaperExportState()
    }

    fun pickerFailed(spec: WallpaperImageSpec) {
        state = WallpaperExportState(WallpaperExportStatus.Failed, spec)
    }

    fun save(context: Context, spec: WallpaperImageSpec, document: Uri? = null) {
        if (state.status == WallpaperExportStatus.Saving) return
        state = WallpaperExportState(WallpaperExportStatus.Saving, spec)
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // A confirmed save owns its file transfer even if the editor closes or rotates.
            val completed = withContext(Dispatchers.IO + NonCancellable) {
                var handedOff = false
                try {
                    val bitmap = WallpaperImage.render(spec) ?: return@withContext false
                    try {
                        if (document != null) {
                            handedOff = true
                            WallpaperImageStore.writeDocument(context, document, bitmap)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            WallpaperImageStore.saveToGallery(context, bitmap)
                        } else {
                            return@withContext false
                        }
                        true
                    } finally {
                        bitmap.recycle()
                    }
                } catch (_: Exception) {
                    false
                } catch (_: OutOfMemoryError) {
                    false
                } finally {
                    if (document != null && !handedOff) WallpaperImageStore.discardEmptyDocument(context, document)
                }
            }
            val status = if (completed) WallpaperExportStatus.Saved else WallpaperExportStatus.Failed
            state = WallpaperExportState(status, spec)
        }
    }
}
