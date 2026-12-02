package com.tosuite.kagetv

import android.app.Application
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class KageApplication : Application(), ImageLoaderFactory {
    companion object {
        @Volatile var activeUserAgent: String = "kage-tv/0.1.0"
        @Volatile var activeToken: String = ""
        @Volatile var activeAuthHeader: String = ""
    }

    override fun newImageLoader(): ImageLoader {
        val imageHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .addInterceptor { chain ->
                val reqBuilder = chain.request().newBuilder()
                    .header("User-Agent", activeUserAgent)
                if (activeToken.isNotBlank()) {
                    reqBuilder.header("X-Emby-Token", activeToken)
                }
                if (activeAuthHeader.isNotBlank()) {
                    reqBuilder.header("X-Emby-Authorization", activeAuthHeader)
                }
                chain.proceed(reqBuilder.build())
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageHttpClient)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "posters"))
                    .maxSizeBytes(64L * 1024L * 1024L) // 64 MB cap for 8GB TV boxes
                    .build()
            }
            .build()
    }
}
