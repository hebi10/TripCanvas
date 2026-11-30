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

internal class WallpaperExportViewModel : ViewModel() {
    var status by mutableStateOf(WallpaperExportStatus.Idle)
        private set

    fun pickerOpened() {
        status = WallpaperExportStatus.Idle
    }

    fun pickerFailed() {
        status = WallpaperExportStatus.Failed
    }

    fun save(context: Context, spec: WallpaperImageSpec, document: Uri? = null) {
        if (status == WallpaperExportStatus.Saving) return
        status = WallpaperExportStatus.Saving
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
            status = if (completed) WallpaperExportStatus.Saved else WallpaperExportStatus.Failed
        }
    }
}
