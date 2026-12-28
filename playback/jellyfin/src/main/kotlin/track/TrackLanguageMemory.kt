package org.jellyfin.playback.jellyfin.track

/** The [title] of a track as the user sees it, and whether its subtitles are only the [forced] ones. */
data class TrackTrait(val title: String?, val forced: Boolean = false)

/**
 * The tracks the user chose last, for the next items of the queue. The app keeps them; read while a stream is requested (any
 * thread) and when it starts, written on the main thread.
 */
interface TrackLanguageMemory {
	/** Language of the audio track chosen last, null when none was chosen. */
	var audioLanguage: String?

	/** Language of the subtitles chosen last, empty when they were turned off, null when nothing was chosen. */
	var subtitleLanguage: String?

	/** What tells the audio track chosen last from others in its language, like a commentary. Null when none was chosen. */
	var audioTrait: TrackTrait?

	/** What tells the subtitles chosen last from others in their language, like forced ones. Null when none were chosen. */
	var subtitleTrait: TrackTrait?

	/** Remembers nothing beyond this object, for a player without an app-wide memory. */
	class InMemory : TrackLanguageMemory {
		@Volatile
		override var audioLanguage: String? = null

		@Volatile
		override var subtitleLanguage: String? = null

		@Volatile
		override var audioTrait: TrackTrait? = null

		@Volatile
		override var subtitleTrait: TrackTrait? = null
	}
}
