package org.jellyfin.androidtv.util.coil

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import okio.Path.Companion.toOkioPath
import org.koin.java.KoinJavaComponent

// Share of the app memory the decoded images may use. The player buffer takes up to half of it
// (see BufferLength), so the image cache stays well below Coil's default of 20 %.
private const val MEMORY_CACHE_SHARE = 0.15

fun imageMemoryCache(context: Context): MemoryCache = MemoryCache.Builder()
	.maxSizePercent(context, MEMORY_CACHE_SHARE)
	.build()

// Posters are small (about 40 KB each): 256 MB holds several large libraries
fun imageDiskCache(context: Context): DiskCache = DiskCache.Builder()
	.directory(context.cacheDir.resolve("image_cache").toOkioPath())
	.maxSizePercent(0.02)
	.minimumMaxSizeBytes(32L * 1024 * 1024)
	.maximumMaxSizeBytes(256L * 1024 * 1024)
	.build()

/**
 * Frees the decoded images before a video starts, so the player buffer gets the memory.
 * The images stay in the disk cache and show again at once after playback.
 */
fun releaseImageMemory() {
	KoinJavaComponent.get<ImageLoader>(ImageLoader::class.java).memoryCache?.clear()
}
