package com.hebi.tripcanvas.data.backup

import android.content.Context
import android.net.Uri
import com.hebi.tripcanvas.data.local.TravelMomentEntity
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Portable photo copies only. This intentionally does not mutate source URIs,
 * existing Room records or user-owned original media.
 */
object TravelMediaArchivePolicy {
    const val MAX_PHOTOS = 100
    const val MAX_PHOTO_BYTES = 25L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 200L * 1024 * 1024

    fun photoPath(index: Int, mimeType: String): String {
        require(index in 0 until MAX_PHOTOS)
        val type = mimeType.lowercase(Locale.ROOT)
        val extension = if (type == "image/heif") "heic" else PortableMediaArchive.extension(type, photo = true)
        return "photos/" + index.toString().padStart(3, '0') + "." + extension
    }

    fun acceptedPhotoCount(moments: List<TravelMomentEntity>, tripId: String): Int {
        require(moments.all { it.tripId == tripId }) { "다른 여행 기록을 포함할 수 없습니다." }
        val count = moments.count { it.photoUri != null }
        require(count in 1..MAX_PHOTOS) { "사진은 1~100개까지 내보낼 수 있습니다." }
        return count
    }

    internal fun readPhoto(input: InputStream, remainingBytes: Long, consume: (ByteArray, Int) -> Unit): Long {
        val limit = minOf(MAX_PHOTO_BYTES, remainingBytes)
        var copied = 0L
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            require(count > 0 && count <= limit - copied) { "사진 백업 용량 제한을 초과했습니다." }
            consume(buffer, count)
            copied += count
        }
        require(copied > 0) { "빈 사진 파일입니다." }
        return copied
    }
}

class PhotoArchiveSourceException(message: String) : IOException(message)

class TravelMediaExportService(private val context: Context) {
    suspend fun validatePhoto(uri: Uri) = withContext(Dispatchers.IO) {
        val task = currentCoroutineContext()
        withPhotoStream(uri, "선택한 사진") { _, stream ->
            TravelMediaArchivePolicy.readPhoto(stream, TravelMediaArchivePolicy.MAX_PHOTO_BYTES) { _, _ ->
                task.ensureActive()
            }
        }
        Unit
    }

    suspend fun export(
        tripId: String,
        destination: Uri,
        moments: List<TravelMomentEntity>
    ): Int = withContext(Dispatchers.IO) {
        val count = TravelMediaArchivePolicy.acceptedPhotoCount(moments, tripId)
        val resolver = context.contentResolver
        require(destination.scheme == "content" && destination.authority != null) {
            "선택한 저장 파일에만 기록할 수 있습니다."
        }
        require(moments.none { it.photoUri?.let(Uri::parse) == destination }) {
            "원본 사진을 내보내기 대상 파일로 지정할 수 없습니다."
        }
        val task = currentCoroutineContext()
        val stage = File.createTempFile("tc-photo-export-", ".zip", context.cacheDir)
        try {
            var totalCopied = 0L
            var photoIndex = 0
            ZipOutputStream(stage.outputStream().buffered()).use { zip ->
                val manifest = JSONArray()
                moments.forEach { moment ->
                    task.ensureActive()
                    val meta = JSONObject()
                        .put("id", moment.id)
                        .put("visitId", moment.visitId ?: JSONObject.NULL)
                        .put("caption", moment.caption)
                        .put("createdAtUtcMillis", moment.createdAtUtcMillis)
                    moment.photoUri?.let { source ->
                        val label = "사진 ${photoIndex + 1}" +
                            moment.caption.take(40).takeIf { it.isNotBlank() }?.let { " ‘$it’" }.orEmpty()
                        withPhotoStream(Uri.parse(source), label) { type, stream ->
                            val entryName = TravelMediaArchivePolicy.photoPath(photoIndex++, type)
                            zip.putNextEntry(ZipEntry(entryName))
                            totalCopied += TravelMediaArchivePolicy.readPhoto(
                                stream, TravelMediaArchivePolicy.MAX_TOTAL_BYTES - totalCopied
                            ) { buffer, size ->
                                task.ensureActive()
                                zip.write(buffer, 0, size)
                            }
                            zip.closeEntry()
                            meta.put("mediaPath", entryName).put("mimeType", type)
                        }
                    }
                    manifest.put(meta)
                }
                val manifestBytes = JSONObject()
                    .put("format", "tripcanvas-media-export")
                    .put("version", 1)
                    .put("tripId", tripId)
                    .put("moments", manifest)
                    .toString().toByteArray(StandardCharsets.UTF_8)
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifestBytes)
                zip.closeEntry()
            }
            val empty = resolver.openInputStream(destination)?.use { it.read() == -1 }
                ?: throw IOException("새 저장 파일을 확인할 수 없습니다.")
            require(empty) { "이미 자료가 있는 파일은 덮어쓰지 않습니다." }
            task.ensureActive()
            try {
                val output = resolver.openOutputStream(destination, "wt")
                    ?: throw IOException("내보내기 파일을 열 수 없습니다.")
                output.use { out ->
                    stage.inputStream().use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            task.ensureActive()
                            val size = input.read(buffer)
                            if (size == -1) break
                            out.write(buffer, 0, size)
                        }
                    }
                }
            } catch (failure: Exception) {
                // The destination was verified empty before writing. Providers can still fail mid-copy.
                runCatching { resolver.openOutputStream(destination, "wt")?.close() }
                throw failure
            }
            count
        } finally {
            stage.delete()
        }
    }

    private fun <T> withPhotoStream(uri: Uri, label: String, read: (String, InputStream) -> T): T {
        val resolver = context.contentResolver
        try {
            require(uri.scheme == "content" && uri.authority != null)
            val type = resolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
            require(type in PortableMediaArchive.photoMimeTypes)
            val input = resolver.openInputStream(uri) ?: throw IOException("사진 원본을 열 수 없습니다.")
            return input.use { read(type, it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw PhotoArchiveSourceException(
                "$label 파일을 읽을 수 없습니다. 지원 형식, 원본 접근 권한, 크기(파일당 25MB, 전체 200MB)를 확인하세요."
            )
        }
    }
}
