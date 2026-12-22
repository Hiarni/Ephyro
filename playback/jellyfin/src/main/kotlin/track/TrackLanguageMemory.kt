package org.jellyfin.playback.jellyfin.track

/**
 * The languages the user chose last, for the next items of the queue. The app keeps them; read while a stream is requested (any
 * thread) and when it starts, written on the main thread.
 */
interface TrackLanguageMemory {
	/** Language of the audio track chosen last, null when none was chosen. */
	var audioLanguage: String?

	/** Language of the subtitles chosen last, empty when they were turned off, null when nothing was chosen. */
	var subtitleLanguage: String?

	/** Remembers nothing beyond this object, for a player without an app-wide memory. */
	class InMemory : TrackLanguageMemory {
		@Volatile
		override var audioLanguage: String? = null

		@Volatile
		override var subtitleLanguage: String? = null
	}
}
