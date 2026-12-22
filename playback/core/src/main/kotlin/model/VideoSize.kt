package org.jellyfin.playback.core.model

data class VideoSize(
	val width: Int,
	val height: Int,
	/**
	 * Width of a pixel relative to its height. Not 1 for anamorphic video (many DVDs and SD channels), which is shown wider or
	 * narrower than its [width] says.
	 */
	val pixelRatio: Float = 1f,
) {
	val aspectRatio: Float get() = (width.toFloat() * pixelRatio / height.toFloat()).takeIf { !it.isNaN() } ?: 0f

	companion object {
		val EMPTY = VideoSize(0, 0)
	}
}
