package org.jellyfin.playback.media3.exoplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import io.github.peerless2012.ass.media.render.AssRenderer
import kotlin.time.Duration

/** By how much the subtitles come later than the file says, earlier when negative. Written by the app, read by the player's thread. */
class SubtitleShift {
	@Volatile
	var delay: Duration = Duration.ZERO
}

/** The renderers of [factory], those for subtitles moved by [shift]. */
@OptIn(UnstableApi::class)
internal fun shiftedRenderersFactory(factory: RenderersFactory, shift: SubtitleShift) =
	RenderersFactory { handler, video, audio, text, metadata ->
		factory.createRenderers(handler, video, audio, text, metadata).map { renderer ->
			// The styled ones are drawn by a renderer without a track of its own
			if (renderer.trackType == C.TRACK_TYPE_TEXT || renderer is AssRenderer) ShiftedRenderer(renderer, shift) else renderer
		}.toTypedArray()
	}

/** Tells the subtitles another time than the picture. */
@OptIn(UnstableApi::class)
internal class ShiftedRenderer(renderer: Renderer, private val shift: SubtitleShift) : ForwardingRenderer(renderer) {
	override fun render(positionUs: Long, elapsedRealtimeUs: Long) =
		super.render(positionUs - shift.delay.inWholeMicroseconds, elapsedRealtimeUs)

	// Later ones must not keep a video from ending
	override fun isEnded(): Boolean = super.isEnded() || hasReadStreamToEnd()
}
