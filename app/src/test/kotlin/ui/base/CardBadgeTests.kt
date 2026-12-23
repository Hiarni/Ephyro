package org.jellyfin.androidtv.ui.base

import androidx.compose.ui.graphics.Color
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.floats.shouldBeGreaterThanOrEqual
import io.kotest.matchers.floats.shouldBeLessThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.CardBadgeColor
import org.jellyfin.androidtv.preference.constant.CardBadgeCountFrom
import org.jellyfin.androidtv.preference.constant.CardBadgeOpacity
import org.jellyfin.androidtv.preference.constant.CardBadgePosition
import org.jellyfin.androidtv.preference.constant.CardBadgeShape
import org.jellyfin.androidtv.preference.constant.CardBadgeSize
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.ui.base.badge.CARD_BADGE_CAPPED_KEY
import org.jellyfin.androidtv.ui.base.badge.CARD_BADGE_NUMBER_CACHE
import org.jellyfin.androidtv.ui.base.badge.CardBadgeCategory
import org.jellyfin.androidtv.ui.base.badge.CardBadgeChoice
import org.jellyfin.androidtv.ui.base.badge.CardBadgeData
import org.jellyfin.androidtv.ui.base.badge.CardBadgeGlassGround
import org.jellyfin.androidtv.ui.base.badge.CardBadgeHidden
import org.jellyfin.androidtv.ui.base.badge.CardBadgeKind
import org.jellyfin.androidtv.ui.base.badge.CardBadgeKindChoice
import org.jellyfin.androidtv.ui.base.badge.CardBadgeLightSign
import org.jellyfin.androidtv.ui.base.badge.CardBadgeLook
import org.jellyfin.androidtv.ui.base.badge.CardBadgeLru
import org.jellyfin.androidtv.ui.base.badge.CardBadgeSettings
import org.jellyfin.androidtv.ui.base.badge.cardBadgeCacheKey
import org.jellyfin.androidtv.ui.base.badge.cardBadgeColor
import org.jellyfin.androidtv.ui.base.badge.cardBadgeCornerLeg
import org.jellyfin.androidtv.ui.base.badge.cardBadgeCornerLift
import org.jellyfin.androidtv.ui.base.badge.cardBadgeCountKey
import org.jellyfin.androidtv.ui.base.badge.cardBadgeCountText
import org.jellyfin.androidtv.ui.base.badge.cardBadgeData
import org.jellyfin.androidtv.ui.base.badge.cardBadgeInset
import org.jellyfin.androidtv.ui.base.badge.cardBadgeScale
import org.jellyfin.androidtv.ui.base.badge.cardBadgeSignOnFill
import org.jellyfin.androidtv.ui.base.badge.placeCardBadges
import org.jellyfin.androidtv.ui.base.focus.customFocusFrameColor
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.item
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.tv.card.CardRecording
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType

/** A 2:3 poster of 150 dp height on a 1080p TV (density 2): 200 x 300 px, badges 48 px, spacing 8 px. */
private const val WIDTH = 200f
private const val HEIGHT = 300f
private const val SPACE = 8f
private const val BADGE = 48f

private class Box(val left: Float, val top: Float, val width: Float, val height: Float) {
	val right get() = left + width
	val bottom get() = top + height

	fun overlaps(other: Box) = left < other.right && other.left < right && top < other.bottom && other.top < bottom
}

private fun cardBadgeCountLabel(count: Int, from: Int, capped: Boolean) = cardBadgeCountText(cardBadgeCountKey(count, from, capped))

class CardBadgeTests : FunSpec({
	fun place(
		position: CardBadgePosition,
		widths: List<Float>,
		coverWidth: Float = WIDTH,
		bottomReserved: Float = 0f,
		lead: Float = 0f,
		leadLift: Float = 0f,
		coverHeight: Float = HEIGHT,
	): List<Box> {
		val out = FloatArray(widths.size * 2)
		val heights = FloatArray(widths.size) { BADGE }
		placeCardBadges(
			position, coverWidth, coverHeight, SPACE, SPACE, bottomReserved, lead, leadLift,
			widths.toFloatArray(), heights, widths.size, out,
		)
		return widths.indices.map { Box(out[it * 2], out[it * 2 + 1], widths[it], BADGE) }
	}

	fun List<Box>.shouldNotOverlap() {
		for (i in indices) for (j in i + 1 until size) this[i].overlaps(this[j]) shouldBe false
	}

	fun List<Box>.shouldStayOnCover(coverWidth: Float = WIDTH) = forEach {
		it.left shouldBeGreaterThanOrEqual SPACE - 0.001f
		it.top shouldBeGreaterThanOrEqual SPACE - 0.001f
		it.right shouldBeLessThanOrEqual coverWidth - SPACE + 0.001f
		it.bottom shouldBeLessThanOrEqual HEIGHT - SPACE + 0.001f
	}

	context("defaults") {
		test("glass, medium, top right, fully opaque, every number, no 9+") {
			UserPreferences.cardBadgeShape.defaultValue shouldBe CardBadgeShape.GLASS
			UserPreferences.cardBadgeSize.defaultValue shouldBe CardBadgeSize.MEDIUM
			UserPreferences.cardBadgePosition.defaultValue shouldBe CardBadgePosition.TOP_END
			UserPreferences.cardBadgeOpacity.defaultValue shouldBe CardBadgeOpacity.FULL
			UserPreferences.cardBadgeCountFrom.defaultValue shouldBe CardBadgeCountFrom.ONE
			UserPreferences.cardBadgeCountCapped.defaultValue shouldBe false
		}

		test("number, watched mark and progress bar keep the violet of earlier versions, the heart is pink") {
			val look = CardBadgeLook.Default
			look.countColor shouldBe EphyroColors.Violet
			look.watchedColor shouldBe EphyroColors.Violet
			look.progressColor shouldBe EphyroColors.Violet
			look.countColor shouldBe colorScheme().badge
			look.progressColor shouldBe colorScheme().rangeControlFill
			look.favoriteColor shouldBe Color(0xFFFF9EC7)
			look.alpha shouldBe 1f
			look.countFrom shouldBe 1
		}

		test("every kind is shown, the medium size is the 24 dp badge of earlier versions") {
			CardBadgeKind.entries.forEach { CardBadgeChoice.Default.kind(it).enabled shouldBe true }
			CardBadgeSize.MEDIUM.heightDp shouldBe 24f
			CardBadgeSize.MEDIUM.textSp shouldBe 11f
		}
	}

	context("mapping") {
		test("the presets are the focus frame's, by name and colour") {
			CardBadgeColor.VIOLET.argb shouldBe 0xFFA78BFA
			FocusFrameColor.entries.forEach { frame ->
				val badge = CardBadgeColor.valueOf(frame.name)
				badge.argb shouldBe frame.argb
				badge.nameRes shouldBe frame.nameRes
			}
		}

		test("the custom colour comes from the hue, as the focus frame's") {
			cardBadgeColor(CardBadgeColor.CUSTOM, 120) shouldBe customFocusFrameColor(120)
			cardBadgeColor(CardBadgeColor.GOLD, 120) shouldBe Color(0xFFFFD98A)
		}

		test("a hidden kind has no colour, the options map to their values") {
			val choice = CardBadgeChoice.Default.copy(
				opacity = CardBadgeOpacity.MEDIUM,
				countFrom = CardBadgeCountFrom.TEN,
				favorite = CardBadgeKindChoice(enabled = false, color = CardBadgeColor.ROSE, hue = 0),
				progress = CardBadgeKindChoice(enabled = true, color = CardBadgeColor.CUSTOM, hue = 200),
			)
			val look = choice.look
			look.favoriteColor.shouldBeNull()
			look.progressColor shouldBe customFocusFrameColor(200)
			look.alpha shouldBe 0.7f
			look.countFrom shouldBe 10
		}

		test("signs are light on the violet as before, dark on light colours") {
			cardBadgeSignOnFill(EphyroColors.Violet) shouldBe CardBadgeLightSign
			cardBadgeSignOnFill(Color(0xFFFFD98A)) shouldBe CardBadgeGlassGround
			cardBadgeSignOnFill(Color(0xFFF4F1FF)) shouldBe CardBadgeGlassGround
		}
	}

	context("settings") {
		fun preferences() = mockk<UserPreferences>(relaxed = true) {
			every { this@mockk[UserPreferences.cardBadgeShape] } returns CardBadgeShape.CORNER
			every { this@mockk[UserPreferences.cardBadgeSize] } returns CardBadgeSize.LARGE
			every { this@mockk[UserPreferences.cardBadgePosition] } returns CardBadgePosition.BOTTOM_START
			every { this@mockk[UserPreferences.cardBadgeOpacity] } returns CardBadgeOpacity.HIGH
			every { this@mockk[UserPreferences.cardBadgeCountFrom] } returns CardBadgeCountFrom.TWO
			every { this@mockk[UserPreferences.cardBadgeCountCapped] } returns true
			every { this@mockk[UserPreferences.cardBadgeHidden] } returns "movies.watched"
			CardBadgeKind.entries.forEach { kind ->
				every { this@mockk[kind.enabledPreference] } returns (kind != CardBadgeKind.FAVORITE)
				every { this@mockk[kind.colorPreference] } returns CardBadgeColor.GOLD
				every { this@mockk[kind.huePreference] } returns 400
			}
		}

		test("the stored settings are read once and shared as state") {
			val userPreferences = preferences()
			val settings = CardBadgeSettings(userPreferences)

			val choice = settings.choice.value
			choice.shape shouldBe CardBadgeShape.CORNER
			choice.size shouldBe CardBadgeSize.LARGE
			choice.position shouldBe CardBadgePosition.BOTTOM_START
			choice.countCapped shouldBe true
			settings.look.value.colorFor(CardBadgeKind.WATCHED, CardBadgeCategory.MOVIES).shouldBeNull()
			choice.count shouldBe CardBadgeKindChoice(true, CardBadgeColor.GOLD, 359)
			settings.look.value.favoriteColor.shouldBeNull()
			settings.look.value.alpha shouldBe 0.85f
			verify(exactly = 1) { userPreferences[UserPreferences.cardBadgeShape] }
		}

		test("a change is saved and shown at once") {
			val userPreferences = preferences()
			val settings = CardBadgeSettings(userPreferences)

			settings.setShape(CardBadgeShape.PILL)
			settings.setEnabled(CardBadgeKind.FAVORITE, true)
			settings.setColor(CardBadgeKind.FAVORITE, CardBadgeColor.CORAL)
			settings.setCountCapped(false)
			settings.setShown(CardBadgeCategory.MOVIES, CardBadgeKind.WATCHED, true)
			settings.setShown(CardBadgeCategory.SERIES, CardBadgeKind.COUNT, false)

			verify { userPreferences[UserPreferences.cardBadgeShape] = CardBadgeShape.PILL }
			verify { userPreferences[UserPreferences.cardBadgeFavorite] = true }
			verify { userPreferences[UserPreferences.cardBadgeFavoriteColor] = CardBadgeColor.CORAL }
			verify { userPreferences[UserPreferences.cardBadgeCountCapped] = false }
			verify { userPreferences[UserPreferences.cardBadgeHidden] = "series.count" }
			settings.look.value.shape shouldBe CardBadgeShape.PILL
			settings.look.value.favoriteColor shouldBe Color(0xFFFF8A7A)
			settings.look.value.countCapped shouldBe false
			settings.look.value.colorFor(CardBadgeKind.WATCHED, CardBadgeCategory.MOVIES) shouldBe settings.look.value.watchedColor
			settings.look.value.colorFor(CardBadgeKind.COUNT, CardBadgeCategory.SERIES).shouldBeNull()
		}

		test("turning the hue picks the custom colour of that kind only") {
			val userPreferences = preferences()
			val settings = CardBadgeSettings(userPreferences)

			settings.setHue(CardBadgeKind.PROGRESS, 120)

			verify { userPreferences[UserPreferences.cardProgressHue] = 120 }
			verify { userPreferences[UserPreferences.cardProgressColor] = CardBadgeColor.CUSTOM }
			settings.look.value.progressColor shouldBe customFocusFrameColor(120)
			settings.choice.value.count.color shouldBe CardBadgeColor.GOLD
		}
	}

	context("number") {
		test("shows from the chosen count on") {
			cardBadgeCountLabel(0, 1, false).shouldBeNull()
			cardBadgeCountLabel(1, 1, false) shouldBe "1"
			cardBadgeCountLabel(1, 2, false).shouldBeNull()
			cardBadgeCountLabel(2, 2, false) shouldBe "2"
			cardBadgeCountLabel(9, 10, false).shouldBeNull()
			cardBadgeCountLabel(10, 10, false) shouldBe "10"
		}

		test("9+ from ten on when chosen, the number itself below") {
			cardBadgeCountLabel(9, 1, true) shouldBe "9"
			cardBadgeCountLabel(10, 1, true) shouldBe "9+"
			cardBadgeCountLabel(250, 1, true) shouldBe "9+"
			cardBadgeCountLabel(250, 1, false) shouldBe "250"
			cardBadgeCountLabel(12, 10, true) shouldBe "9+"
		}

		test("cards ask for the number without building its text: all 9+ share one measured text") {
			cardBadgeCountKey(0, 1, false) shouldBe 0
			cardBadgeCountKey(5, 10, true) shouldBe 0
			cardBadgeCountKey(5, 1, true) shouldBe 5
			cardBadgeCountKey(10, 1, true) shouldBe CARD_BADGE_CAPPED_KEY
			cardBadgeCountKey(99, 1, true) shouldBe CARD_BADGE_CAPPED_KEY
			cardBadgeCountText(CARD_BADGE_CAPPED_KEY) shouldBe "9+"
			cardBadgeCountText(0).shouldBeNull()
			cardBadgeCountText(42) shouldBe "42"
		}
	}

	context("size") {
		test("covers of the usual sizes keep the chosen size") {
			cardBadgeScale(100f, 150f) shouldBe 1f
			cardBadgeScale(231f, 130f) shouldBe 1f
			cardBadgeScale(150f, 150f) shouldBe 1f
			cardBadgeScale(703f, 130f) shouldBe 1f
		}

		test("small covers shrink the badges, large ones grow them, within limits and in 5 % steps") {
			cardBadgeScale(80f, 120f) shouldBe 0.8f
			cardBadgeScale(50f, 75f) shouldBe 0.65f
			cardBadgeScale(20f, 30f) shouldBe 0.65f
			cardBadgeScale(180f, 270f) shouldBe 1.2f
			cardBadgeScale(400f, 600f) shouldBe 1.4f
			cardBadgeScale(83f, 124f) shouldBe 0.85f
		}

		test("inside rounded corners badges with corners keep clear of the rounding, circles stay where they were") {
			cardBadgeInset(CardBadgeShape.CIRCLE, SPACE, 24f) shouldBe SPACE
			cardBadgeInset(CardBadgeShape.GLASS, SPACE, 0f) shouldBe SPACE
			cardBadgeInset(CardBadgeShape.GLASS, SPACE, 24f) shouldBe (24f * 0.3f + SPACE / 2 plusOrMinus 0.001f)
			// The badge's own corner lies inside the cover's rounding
			val inset = cardBadgeInset(CardBadgeShape.SQUARE, SPACE, 24f)
			val distance = kotlin.math.sqrt(2f) * (24f - inset)
			distance shouldBeLessThanOrEqual 24f
		}

		test("the corner triangle is one and a half badges long, longer for a wide number") {
			cardBadgeCornerLeg(BADGE, 20f, 20f, 4f) shouldBe BADGE * 1.5f
			val leg = cardBadgeCornerLeg(BADGE, 60f, 30f, 4f)
			// The number's far corner, around the sign's centre at 30 % of the leg, stays inside the slanted edge
			val center = leg * 0.3f
			(center + 30f + center + 15f <= leg - 4f + 0.001f).shouldBeTrue()
		}
	}

	context("placement") {
		test("one badge sits in the corner, as before") {
			val badge = place(CardBadgePosition.TOP_END, listOf(BADGE)).single()
			badge.left shouldBe WIDTH - SPACE - BADGE
			badge.top shouldBe SPACE
		}

		test("two badges sit side by side along the edge, the first in the corner") {
			val (first, second) = place(CardBadgePosition.TOP_END, listOf(64f, BADGE))
			first.right shouldBe WIDTH - SPACE
			second.right shouldBe first.left - SPACE
			second.top shouldBe first.top
			listOf(first, second).shouldNotOverlap()
			listOf(first, second).shouldStayOnCover()
		}

		test("on the left they are mirrored") {
			val (first, second) = place(CardBadgePosition.TOP_START, listOf(64f, BADGE))
			first.left shouldBe SPACE
			second.left shouldBe first.right + SPACE
		}

		test("on a narrow cover they go below each other") {
			val boxes = place(CardBadgePosition.TOP_END, listOf(64f, BADGE), coverWidth = 120f)
			boxes[1].top shouldBe boxes[0].bottom + SPACE
			boxes[1].right shouldBe 120f - SPACE
			boxes.shouldNotOverlap()
			boxes.shouldStayOnCover(120f)
		}

		test("at the bottom they stay above the progress bar and the title, also below each other") {
			val reserved = 70f
			place(CardBadgePosition.BOTTOM_END, listOf(64f, BADGE), bottomReserved = reserved).forEach {
				it.bottom shouldBe HEIGHT - reserved - SPACE
			}
			val stacked = place(CardBadgePosition.BOTTOM_START, listOf(64f, BADGE), coverWidth = 120f, bottomReserved = reserved)
			stacked[0].bottom shouldBe HEIGHT - reserved - SPACE
			stacked[1].bottom shouldBe stacked[0].top - SPACE
			stacked.shouldNotOverlap()
		}

		test("on a flat cover with a title the bottom badges stay on the cover instead of rising above it") {
			// A thumb of 46 dp height in the smallest grid size, focused with an overlay title and a progress bar
			val flat = 92f
			val reserved = 86f
			val row = place(CardBadgePosition.BOTTOM_END, listOf(BADGE, BADGE), bottomReserved = reserved, coverHeight = flat)
			row.forEach {
				it.top shouldBeGreaterThanOrEqual SPACE
				it.bottom shouldBeLessThanOrEqual flat - SPACE
			}
			row.shouldNotOverlap()
			// Below each other on a narrow, flat cover they keep the top inset as well
			val column = place(CardBadgePosition.BOTTOM_START, listOf(BADGE, BADGE), coverWidth = 80f, bottomReserved = reserved,
				coverHeight = 2 * BADGE + 3 * SPACE)
			column.forEach { it.top shouldBeGreaterThanOrEqual SPACE }
			column.shouldNotOverlap()
			// Where there is room, as much of the reserve as fits stays free
			val partly = place(CardBadgePosition.BOTTOM_END, listOf(BADGE), bottomReserved = reserved, coverHeight = 100f).single()
			partly.top shouldBe SPACE
			partly.bottom shouldBe 100f - SPACE - (100f - 2 * SPACE - BADGE)
		}

		test("the corner triangle is lifted above a title only as far as it stays on the cover") {
			cardBadgeCornerLift(40f, HEIGHT, 72f) shouldBe 40f
			cardBadgeCornerLift(40f, 92f, 72f) shouldBe 20f
			cardBadgeCornerLift(40f, 60f, 72f) shouldBe 0f
		}

		test("next to a corner triangle the badges keep out of it") {
			val leg = 72f
			val badge = place(CardBadgePosition.TOP_END, listOf(BADGE), lead = leg).single()
			badge.right shouldBe WIDTH - leg - SPACE
			// Below it on a narrow cover
			val stacked = place(CardBadgePosition.TOP_END, listOf(BADGE, BADGE), coverWidth = 140f, lead = leg)
			stacked[0].top shouldBe leg + SPACE
			stacked.shouldNotOverlap()
			// At the bottom, the triangle lifted above a title
			val bottom = place(CardBadgePosition.BOTTOM_END, listOf(BADGE, BADGE), coverWidth = 140f, bottomReserved = 60f, lead = leg,
				leadLift = 40f)
			bottom[0].bottom shouldBe HEIGHT - 40f - leg - SPACE
		}
	}

	context("item data") {
		test("watched mark, number, favourite and progress come from the user data") {
			val movie = item(BaseItemKind.MOVIE, mediaType = MediaType.VIDEO, userData = userData(favorite = true, played = true))
			val data = movie.cardBadgeData()
			data.watched shouldBe true
			data.favorite shouldBe true
			data.unplayedCount shouldBe 0

			val series = item(BaseItemKind.SERIES, userData = userData(unplayed = 12))
			series.cardBadgeData().unplayedCount shouldBe 12
			series.cardBadgeData().progress.shouldBeNull()
			series.cardBadgeData().recording shouldBe CardRecording.NONE
		}

		test("every category hides its kinds on its own") {
			val look = CardBadgeLook.Default.copy(
				hidden = CardBadgeHidden.Default.with(CardBadgeCategory.MOVIES, CardBadgeKind.WATCHED, shown = false),
			)
			val movie = item(BaseItemKind.MOVIE, userData = userData(favorite = true, played = true)).cardBadgeData()
			val episode = item(BaseItemKind.EPISODE, userData = userData(played = true)).cardBadgeData()

			look.colorFor(CardBadgeKind.WATCHED, movie.category).shouldBeNull()
			look.colorFor(CardBadgeKind.FAVORITE, movie.category) shouldBe look.favoriteColor
			look.colorFor(CardBadgeKind.WATCHED, episode.category) shouldBe look.watchedColor
			look.copy(watchedColor = null).colorFor(CardBadgeKind.WATCHED, episode.category).shouldBeNull()
		}

		test("recordings are a category of their own whatever the server sends") {
			val movie = item(BaseItemKind.MOVIE, userData = userData(played = true))
			movie.cardBadgeData().category shouldBe CardBadgeCategory.MOVIES
			movie.cardBadgeData(CardBadgeCategory.RECORDINGS).category shouldBe CardBadgeCategory.RECORDINGS
		}
	}

	context("categories") {
		test("items find their category, channels and folders have none") {
			CardBadgeCategory.of(BaseItemKind.SEASON, MediaType.UNKNOWN) shouldBe CardBadgeCategory.EPISODES
			CardBadgeCategory.of(BaseItemKind.BOX_SET, MediaType.UNKNOWN) shouldBe CardBadgeCategory.COLLECTIONS
			CardBadgeCategory.of(BaseItemKind.MUSIC_ALBUM, MediaType.UNKNOWN) shouldBe CardBadgeCategory.MUSIC
			CardBadgeCategory.of(BaseItemKind.PLAYLIST, MediaType.AUDIO) shouldBe CardBadgeCategory.MUSIC
			CardBadgeCategory.of(BaseItemKind.PLAYLIST, MediaType.VIDEO) shouldBe CardBadgeCategory.COLLECTIONS
			CardBadgeCategory.of(BaseItemKind.PHOTO, MediaType.PHOTO) shouldBe CardBadgeCategory.PHOTOS
			CardBadgeCategory.of(BaseItemKind.TV_CHANNEL, MediaType.VIDEO).shouldBeNull()
			CardBadgeCategory.of(BaseItemKind.COLLECTION_FOLDER, MediaType.UNKNOWN).shouldBeNull()
		}

		test("by default collections, music and photos go without the watched mark") {
			val hidden = CardBadgeHidden.parse(UserPreferences.cardBadgeHidden.defaultValue)
			hidden shouldBe CardBadgeHidden.Default
			for (category in CardBadgeCategory.entries) for (kind in category.offered) {
				hidden.shows(category, kind) shouldBe (kind !in category.hiddenByDefault)
			}
			CardBadgeCategory.entries.filter { it.hiddenByDefault.isNotEmpty() } shouldBe
				listOf(CardBadgeCategory.COLLECTIONS, CardBadgeCategory.MUSIC, CardBadgeCategory.PHOTOS)
		}

		test("kinds that make no sense for a category never show, without a category everything does") {
			val nothingHidden = CardBadgeHidden.parse("")
			nothingHidden.shows(CardBadgeCategory.MUSIC, CardBadgeKind.COUNT) shouldBe false
			nothingHidden.shows(CardBadgeCategory.MUSIC, CardBadgeKind.WATCHED) shouldBe true
			CardBadgeKind.entries.forEach { CardBadgeHidden.Default.shows(null, it) shouldBe true }
		}

		test("every single choice survives saving, unknown names are skipped") {
			for (category in CardBadgeCategory.entries) for (kind in category.offered) {
				val hidden = CardBadgeHidden.parse("").with(category, kind, shown = false)
				hidden.serialize() shouldBe "${category.key}.${kind.key}"
				CardBadgeHidden.parse(hidden.serialize()) shouldBe hidden
				hidden.with(category, kind, shown = true) shouldBe CardBadgeHidden.parse("")
			}
			CardBadgeHidden.parse("games.watched,movies.stars,series.count").serialize() shouldBe "series.count"
		}
	}

	context("caches") {
		test("a hit keeps its value, the value used longest ago makes room") {
			val cache = CardBadgeLru<String>(3)
			cache[1] = "a"
			cache[2] = "b"
			cache[3] = "c"
			cache[1] shouldBe "a"
			cache[4] = "d"
			cache[2].shouldBeNull()
			cache[1] shouldBe "a"
			cache[3] shouldBe "c"
			cache[4] shouldBe "d"
		}

		test("more different numbers than the old 32 places, drawn in turn frame after frame, are measured once") {
			val cache = CardBadgeLru<Any>(CARD_BADGE_NUMBER_CACHE)
			val sizes = listOf(1100, 1375)
			val keys = sizes.flatMap { size -> (1..60).map { cardBadgeCacheKey(it, size) } } +
				sizes.map { cardBadgeCacheKey(CARD_BADGE_CAPPED_KEY, it) }
			var measured = 0
			val first = keys.associateWith { Any() }
			repeat(3) {
				keys.forEach { key ->
					val value = cache[key] ?: first.getValue(key).also {
						measured++
						cache[key] = it
					}
					(value === first.getValue(key)).shouldBeTrue()
				}
			}
			measured shouldBe keys.size
		}

		test("the key keeps the number and the size apart, also for 9+") {
			cardBadgeCacheKey(CARD_BADGE_CAPPED_KEY, 1100) shouldBe (-1L shl 32 or 1100L)
			(cardBadgeCacheKey(1, 1100) == cardBadgeCacheKey(1100, 1)) shouldBe false
			(cardBadgeCacheKey(CARD_BADGE_CAPPED_KEY, 1) == cardBadgeCacheKey(-2, 1)) shouldBe false
		}
	}
})
