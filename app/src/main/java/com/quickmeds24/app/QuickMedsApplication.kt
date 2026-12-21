package com.quickmeds24.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.quickmeds24.app.data.local.TokenManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Configures Coil globally (Android equivalent of iOS SDWebImage):
 * - Downloads each brand/product image lazily ONLY when its UI card scrolls into view.
 * - Persists downloaded images in a 100 MB disk cache + 25% RAM memory cache
 *   so each URL downloads only once across app launches.
 */
class QuickMedsApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        TokenManager.init(this)
    }

    override fun newImageLoader(): ImageLoader {
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(okHttpClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("brand_image_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L) // 100 MB persistent cache
                    .build()
            }
            .respectCacheHeaders(false) // Keep cached once downloaded instead of re-fetching
            .crossfade(true)
            .build()
    }
}
