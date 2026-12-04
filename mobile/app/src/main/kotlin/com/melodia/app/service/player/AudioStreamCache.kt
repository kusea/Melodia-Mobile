package com.melodia.app.service.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

@OptIn(UnstableApi::class)
object AudioStreamCache {
    private const val CACHE_DIR_NAME = "melodia_stream_cache"
    const val MAX_CACHE_BYTES = 500L * 1024L * 1024L // 500 MB LRU stream cache

    @Volatile
    private var instance: SimpleCache? = null

    fun get(context: Context): SimpleCache {
        return instance ?: synchronized(this) {
            instance ?: createCache(context.applicationContext).also { instance = it }
        }
    }

    fun usedBytes(context: Context): Long = runCatching {
        get(context).cacheSpace
    }.getOrDefault(0L)

    fun clear(context: Context) {
        synchronized(this) {
            val cache = instance
            if (cache != null) {
                runCatching {
                    cache.keys.toList().forEach { key ->
                        cache.removeResource(key)
                    }
                }
            } else {
                runCatching { File(context.applicationContext.cacheDir, CACHE_DIR_NAME).deleteRecursively() }
            }
        }
    }

    private fun createCache(appContext: Context): SimpleCache {
        val cacheDir = File(appContext.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
        val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
        val dbProvider = StandaloneDatabaseProvider(appContext)
        return SimpleCache(cacheDir, evictor, dbProvider)
    }
}
