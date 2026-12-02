package com.tjshea.tube

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.tjshea.tube.data.YtRepo
import com.tjshea.tube.net.Http
import com.tjshea.tube.net.OkDownloader
import com.tjshea.tube.playback.Playback
import com.tjshea.tube.playback.Prefs
import okio.Path.Companion.toOkioPath

@UnstableApi
class TubeApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        YtRepo.init(OkDownloader())
        Playback.init(this)
    }

    /** Small caches: thumbnails are the only big memory consumer besides the video decoder. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
            .memoryCache { MemoryCache.Builder().maxSizeBytes(10L * 1024 * 1024).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("img").toOkioPath()).maxSizeBytes(40L * 1024 * 1024).build() }
            .build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) SingletonImageLoader.get(this).memoryCache?.clear()
    }
}
