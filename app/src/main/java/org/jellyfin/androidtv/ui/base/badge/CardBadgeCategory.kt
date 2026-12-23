package org.jellyfin.androidtv.ui.base.badge

import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType

/**
 * What a card stands for, as far as its badges go: every category can hide each kind of badge that makes sense for it
 * ([offered]) on its own. Kinds that are not offered never show; items without a category (channels, programs, folders,
 * books) follow the general switches only.
 */
enum class CardBadgeCategory(
	/** Name in the stored setting and the route. */
	val key: String,
	@StringRes val nameRes: Int,
	val offered: Set<CardBadgeKind>,
	val hiddenByDefault: Set<CardBadgeKind> = emptySet(),
) {
	MOVIES("movies", R.string.pref_card_badges_movies, setOf(CardBadgeKind.WATCHED, CardBadgeKind.FAVORITE, CardBadgeKind.PROGRESS)),
	SERIES("series", R.string.pref_card_badges_series, setOf(CardBadgeKind.COUNT, CardBadgeKind.WATCHED, CardBadgeKind.FAVORITE)),
	EPISODES("episodes", R.string.pref_card_badges_episodes, CardBadgeKind.entries.toSet()),
	COLLECTIONS(
		"collections",
		R.string.pref_card_badges_collections,
		setOf(CardBadgeKind.COUNT, CardBadgeKind.WATCHED, CardBadgeKind.FAVORITE),
		hiddenByDefault = setOf(CardBadgeKind.WATCHED),
	),
	MUSIC(
		"music",
		R.string.pref_card_badges_music,
		// The progress is that of the song playing right now
		setOf(CardBadgeKind.WATCHED, CardBadgeKind.FAVORITE, CardBadgeKind.PROGRESS),
		hiddenByDefault = setOf(CardBadgeKind.WATCHED),
	),
	PHOTOS(
		"photos",
		R.string.pref_card_badges_photos,
		setOf(CardBadgeKind.WATCHED, CardBadgeKind.FAVORITE, CardBadgeKind.PROGRESS),
		hiddenByDefault = setOf(CardBadgeKind.WATCHED),
	),
	RECORDINGS("recordings", R.string.pref_card_badges_recordings, setOf(CardBadgeKind.WATCHED, CardBadgeKind.FAVORITE, CardBadgeKind.PROGRESS)),
	;

	companion object {
		/** The category of an item of [type], null for the general switches only. */
		fun of(type: BaseItemKind, mediaType: MediaType): CardBadgeCategory? = when (type) {
			BaseItemKind.MOVIE -> MOVIES
			BaseItemKind.SERIES -> SERIES
			BaseItemKind.SEASON, BaseItemKind.EPISODE -> EPISODES
			BaseItemKind.BOX_SET -> COLLECTIONS
			BaseItemKind.PLAYLIST -> if (mediaType == MediaType.AUDIO) MUSIC else COLLECTIONS
			BaseItemKind.AUDIO,
			BaseItemKind.AUDIO_BOOK,
			BaseItemKind.MUSIC_ALBUM,
			BaseItemKind.MUSIC_ARTIST,
			BaseItemKind.MUSIC_GENRE -> MUSIC
			BaseItemKind.PHOTO,
			BaseItemKind.PHOTO_ALBUM,
			BaseItemKind.VIDEO,
			BaseItemKind.MUSIC_VIDEO,
			BaseItemKind.TRAILER -> PHOTOS
			BaseItemKind.RECORDING -> RECORDINGS
			else -> null
		}
	}
}

/**
 * Which kinds of badges are hidden in which category, one bit each: cards ask while they draw, so nothing is looked up
 * by name or allocated there.
 */
@JvmInline
value class CardBadgeHidden(private val bits: Int) {
	/** Whether [kind] shows on cards of [category]; without a category everything does. */
	fun shows(category: CardBadgeCategory?, kind: CardBadgeKind): Boolean =
		category == null || (bits or NotOffered) and bit(category, kind) == 0

	fun with(category: CardBadgeCategory, kind: CardBadgeKind, shown: Boolean): CardBadgeHidden =
		CardBadgeHidden(if (shown) bits and bit(category, kind).inv() else bits or bit(category, kind))

	/** As stored: "music.watched,photos.watched". */
	fun serialize(): String = buildList {
		for (category in CardBadgeCategory.entries) for (kind in category.offered) {
			if (bits and bit(category, kind) != 0) add("${category.key}.${kind.key}")
		}
	}.joinToString(",")

	companion object {
		private val NotOffered = bitsOf { category, kind -> kind !in category.offered }

		val Default = CardBadgeHidden(bitsOf { category, kind -> kind in category.hiddenByDefault })

		/** Unknown names (of a newer version) are skipped. */
		fun parse(value: String): CardBadgeHidden {
			val names = value.split(',')
			return CardBadgeHidden(bitsOf { category, kind -> "${category.key}.${kind.key}" in names })
		}

		private fun bit(category: CardBadgeCategory, kind: CardBadgeKind) =
			1 shl (category.ordinal * CardBadgeKind.entries.size + kind.ordinal)

		private inline fun bitsOf(hidden: (CardBadgeCategory, CardBadgeKind) -> Boolean): Int {
			var bits = 0
			for (category in CardBadgeCategory.entries) for (kind in CardBadgeKind.entries) {
				if (hidden(category, kind)) bits = bits or bit(category, kind)
			}
			return bits
		}
	}
}
