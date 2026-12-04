package com.melodia.app.service.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import com.melodia.app.data.local.security.AesCipherManager
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

@OptIn(UnstableApi::class)
class EncryptedFileDataSource : BaseDataSource(/* isNetwork = */ false) {

    private var currentUri: Uri? = null
    private var decryptStream: InputStream? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        currentUri = dataSpec.uri
        val filePath = dataSpec.uri.path
            ?: throw IllegalArgumentException("Missing encrypted file path in ${dataSpec.uri}")
        val file = File(filePath)
        if (!file.exists()) {
            throw java.io.FileNotFoundException("Encrypted audio file not found: $filePath")
        }

        val fileLen = file.length()
        val rawStream = FileInputStream(file)
        try {
            val stream = AesCipherManager.getDecryptStream(rawStream)
            var toSkip = dataSpec.position
            while (toSkip > 0) {
                val skipped = stream.skip(toSkip)
                if (skipped <= 0) {
                    if (stream.read() == -1) break
                    toSkip -= 1
                } else {
                    toSkip -= skipped
                }
            }
            decryptStream = stream
            opened = true
            transferStarted(dataSpec)
            val overheadBytes = 12L + 16L // 12-byte IV + 16-byte GCM tag
            return if (fileLen >= overheadBytes) {
                (fileLen - overheadBytes - dataSpec.position).coerceAtLeast(0L)
            } else {
                C.LENGTH_UNSET.toLong()
            }
        } catch (t: Throwable) {
            runCatching { rawStream.close() }
            throw t
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val stream = decryptStream ?: return C.RESULT_END_OF_INPUT
        val bytesRead = stream.read(buffer, offset, length)
        if (bytesRead == -1) return C.RESULT_END_OF_INPUT
        bytesTransferred(bytesRead)
        return bytesRead
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        try {
            decryptStream?.close()
        } finally {
            decryptStream = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}

@OptIn(UnstableApi::class)
class EncryptedOrDefaultDataSourceFactory(
    context: Context
) : DataSource.Factory {

    private val appContext = context.applicationContext
    private val httpFactory = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(30_000)
        .setAllowCrossProtocolRedirects(false)

    private val defaultFactory = DefaultDataSource.Factory(appContext, httpFactory)

    private val cachedHttpFactory = CacheDataSource.Factory()
        .setCache(AudioStreamCache.get(appContext))
        .setUpstreamDataSourceFactory(httpFactory)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    override fun createDataSource(): DataSource {
        val delegate = defaultFactory.createDataSource()
        val cachedHttpDelegate = cachedHttpFactory.createDataSource()
        return object : DataSource {
            private var active: DataSource? = null

            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
                delegate.addTransferListener(transferListener)
                cachedHttpDelegate.addTransferListener(transferListener)
            }

            override fun open(dataSpec: DataSpec): Long {
                val scheme = dataSpec.uri.scheme?.lowercase()
                val chosen = when (scheme) {
                    "melodia-enc" -> EncryptedFileDataSource()
                    "http", "https" -> cachedHttpDelegate
                    else -> delegate
                }
                active = chosen
                return chosen.open(dataSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

            override fun getUri(): Uri? = active?.uri

            override fun close() {
                active?.close()
                active = null
            }
        }
    }
}
