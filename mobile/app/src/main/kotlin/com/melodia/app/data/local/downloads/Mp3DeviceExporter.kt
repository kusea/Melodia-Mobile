package com.melodia.app.data.local.downloads

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.melodia.app.data.local.security.AesCipherManager
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.Mp3ExportResult
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

sealed interface ExportAudioSource {
    data class EncryptedLocal(val filePath: String) : ExportAudioSource
    data class RemoteUrl(val url: String) : ExportAudioSource
}

object Mp3ExportPolicy {
    private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")
    private val MULTISPACE = Regex("\\s+")

    fun sanitizeSegment(raw: String, maxLen: Int = 80): String {
        val cleaned = raw
            .replace(INVALID_FILENAME_CHARS, " ")
            .replace(MULTISPACE, " ")
            .trim(' ', '.')
        return if (cleaned.length > maxLen) {
            cleaned.substring(0, maxLen).trim(' ', '.')
        } else {
            cleaned
        }
    }

    fun buildMp3FileName(title: String, artist: String): String {
        val cleanTitle = sanitizeSegment(title)
        val cleanArtist = sanitizeSegment(artist)
        val stem = when {
            cleanTitle.isNotEmpty() && cleanArtist.isNotEmpty() -> "$cleanTitle - $cleanArtist"
            cleanTitle.isNotEmpty() -> cleanTitle
            cleanArtist.isNotEmpty() -> cleanArtist
            else -> "melodia_track"
        }
        return "$stem.mp3"
    }

    fun resolveAudioSource(
        localEncryptedPath: String?,
        audioUrl: String,
        isOnline: Boolean
    ): ExportAudioSource {
        if (!localEncryptedPath.isNullOrBlank()) {
            return ExportAudioSource.EncryptedLocal(localEncryptedPath)
        }
        val cleanUrl = audioUrl.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            throw IllegalArgumentException("Audio URL must start with http:// or https://")
        }
        if (!isOnline) {
            throw IllegalStateException("No internet connection")
        }
        return ExportAudioSource.RemoteUrl(cleanUrl)
    }

    fun allocateUniqueLegacyFile(directory: File, fileName: String): File {
        val candidate = File(directory, fileName)
        if (!candidate.exists()) return candidate
        val stem = fileName.removeSuffix(".mp3")
        var counter = 1
        while (true) {
            val next = File(directory, "$stem ($counter).mp3")
            if (!next.exists()) return next
            counter++
        }
    }
}

class Mp3DeviceExporter(
    private val context: Context,
    private val localDownloadStore: LocalDownloadStore,
    private val isOnlineProvider: () -> Boolean = { true }
) {

    companion object {
        private const val SUBFOLDER_NAME = "Melodia"
        private const val MIME_MP3 = "audio/mpeg"

        private val httpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun export(song: Song): Mp3ExportResult {
        val localPath = localDownloadStore.getLocalFilePath(song.id)
        val source = Mp3ExportPolicy.resolveAudioSource(
            localEncryptedPath = localPath,
            audioUrl = song.audioUrl,
            isOnline = isOnlineProvider()
        )
        val fileName = Mp3ExportPolicy.buildMp3FileName(song.title, song.artist)

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportViaMediaStore(source, fileName)
        } else {
            exportLegacyExternalDownloads(source, fileName)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun exportViaMediaStore(source: ExportAudioSource, fileName: String): Mp3ExportResult {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER_NAME"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_MP3)
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create file in Downloads")

        try {
            val outStream = resolver.openOutputStream(uri)
                ?: throw IOException("Unable to open output stream for $fileName")
            outStream.use { out ->
                streamSourceToOutput(source, out)
            }

            val doneValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)

            val savedName = resolver.query(
                uri,
                arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: fileName

            return Mp3ExportResult(
                fileName = savedName,
                relativeFolder = "Download/$SUBFOLDER_NAME"
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    @Suppress("DEPRECATION")
    private fun exportLegacyExternalDownloads(source: ExportAudioSource, fileName: String): Mp3ExportResult {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            throw SecurityException("PERMISSION_DENIED")
        }

        val downloadsRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val melodiaDir = File(downloadsRoot, SUBFOLDER_NAME).apply { mkdirs() }
        val targetFile = Mp3ExportPolicy.allocateUniqueLegacyFile(melodiaDir, fileName)
        val tempFile = File(melodiaDir, ".${System.currentTimeMillis()}_${targetFile.name}.tmp")

        try {
            FileOutputStream(tempFile).use { out ->
                streamSourceToOutput(source, out)
                out.flush()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(targetFile.absolutePath),
                arrayOf(MIME_MP3),
                null
            )
            return Mp3ExportResult(
                fileName = targetFile.name,
                relativeFolder = "Download/$SUBFOLDER_NAME"
            )
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            throw t
        }
    }

    private fun streamSourceToOutput(source: ExportAudioSource, output: OutputStream) {
        when (source) {
            is ExportAudioSource.EncryptedLocal -> {
                val encFile = File(source.filePath)
                if (!encFile.exists()) {
                    throw IOException("Encrypted audio file not found")
                }
                encFile.inputStream().use { rawIn ->
                    AesCipherManager.getDecryptStream(rawIn).use { decIn ->
                        copyStream(decIn, output)
                    }
                }
            }
            is ExportAudioSource.RemoteUrl -> {
                val request = Request.Builder().url(source.url).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Empty response body")
                    body.byteStream().use { netIn ->
                        copyStream(netIn, output)
                    }
                }
            }
        }
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
        }
        output.flush()
    }
}
