package org.jellyfin.androidtv.util

import android.graphics.Bitmap
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.allowHardware
import timber.log.Timber

/**
 * Some cheap projectors can't put a picture into the memory of the graphics chip: every one fails and no artwork is ever shown. Once a
 * picture failed and [hardwareWorks] says no, all are kept in the normal memory.
 */
class HardwareBitmapFallback(
	private val hardwareWorks: () -> Boolean = ::hardwareBitmapsWork,
) : Interceptor {
	@Volatile
	private var broken = false

	override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
		if (broken) return chain.inNormalMemory()

		val result = chain.proceed()
		if (result !is ErrorResult || !chain.request.allowHardware || hardwareWorks()) return result

		Timber.w("This device has no hardware bitmaps, going on without them")
		broken = true
		return chain.inNormalMemory()
	}

	private suspend fun Interceptor.Chain.inNormalMemory() =
		withRequest(request.newBuilder().allowHardware(false).build()).proceed()
}

private fun hardwareBitmapsWork(): Boolean {
	if (!AndroidVersion.isAtLeastO) return true
	val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
	return runCatching { bitmap.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() != null
}
