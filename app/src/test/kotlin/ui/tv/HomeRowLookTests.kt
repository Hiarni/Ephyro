package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.tv.card.CardShape
import org.jellyfin.androidtv.ui.tv.card.hasShape
import org.jellyfin.androidtv.ui.tv.card.shapedImage
import org.jellyfin.androidtv.ui.tv.home.HomeRowDef
import org.jellyfin.androidtv.ui.tv.home.HomeRowDefs
import org.jellyfin.androidtv.ui.tv.home.HomeRowLook
import org.jellyfin.androidtv.ui.tv.home.HomeRowLooks
import org.jellyfin.androidtv.ui.tv.home.HomeRowSettings
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

class HomeRowLookTests : FunSpec({
	val latest = HomeBackdrop.latestKey(UUID.randomUUID())
	fun item(type: BaseItemKind) = BaseItemDto(id = UUID.randomUUID(), type = type)

	test("looks survive being stored, the default is not") {
		val looks = mapOf(latest to HomeRowLook(120, CardShape.LANDSCAPE), "resume" to HomeRowLook(80))
		HomeRowLooks.parse(HomeRowLooks.serialize(looks + ("nextup" to HomeRowLook()))) shouldBe looks
	}

	test("a row can have a number of titles of its own, looks from before have none") {
		val looks = mapOf(latest to HomeRowLook(count = 20))
		HomeRowLooks.serialize(looks) shouldBe "$latest=100/AUTO/20"
		HomeRowLooks.parse(HomeRowLooks.serialize(looks)) shouldBe looks
		HomeRowLooks.parse("$latest=100/POSTER")[latest] shouldBe HomeRowLook(shape = CardShape.POSTER)
		HomeRowLooks.parse("$latest=100/AUTO/9999")[latest]?.count shouldBe 100
	}

	test("broken values fall back instead of failing") {
		HomeRowLooks.parse("") shouldBe emptyMap()
		HomeRowLooks.parse("nonsense,=5/AUTO,a=x/AUTO,resume=900/ROUND") shouldBe mapOf("resume" to HomeRowLook(150))
	}

	test("a look belongs to its row only and leaves the Live TV buttons alone") {
		val rows = HomeRowDefs.of(
			HomeRowSettings(
				sections = listOf(HomeSectionType.RESUME, HomeSectionType.NEXT_UP, HomeSectionType.LIVE_TV),
				liveTvAccess = true,
				looks = mapOf(
					HomeBackdrop.homeKey(HomeSectionType.RESUME) to HomeRowLook(80, CardShape.POSTER),
					HomeBackdrop.homeKey(HomeSectionType.LIVE_TV) to HomeRowLook(120),
				),
			),
			emptyList(),
		)
		rows.map { it.cardHeight } shouldBe listOf(120, HomeRowDef.CARD_HEIGHT, HomeRowDef.BUTTON_HEIGHT, 180)
		rows.map { it.shape } shouldBe listOf(CardShape.POSTER, CardShape.AUTO, CardShape.AUTO, CardShape.AUTO)
	}

	test("music and folders keep the shape of their picture") {
		item(BaseItemKind.MOVIE).hasShape(CardShape.POSTER) shouldBe true
		item(BaseItemKind.MOVIE).hasShape(CardShape.AUTO) shouldBe false
		item(BaseItemKind.MUSIC_ALBUM).hasShape(CardShape.LANDSCAPE) shouldBe false
	}

	test("a landscape film takes thumb, then backdrop, then its poster") {
		val movie = item(BaseItemKind.MOVIE).copy(
			imageTags = mapOf(ImageType.PRIMARY to "poster", ImageType.THUMB to "thumb"),
			backdropImageTags = listOf("backdrop"),
		)
		movie.shapedImage(CardShape.LANDSCAPE, false)?.tag shouldBe "thumb"
		val plain = movie.copy(imageTags = mapOf(ImageType.PRIMARY to "poster"))
		plain.shapedImage(CardShape.LANDSCAPE, false)?.tag shouldBe "backdrop"
		plain.copy(backdropImageTags = null).shapedImage(CardShape.LANDSCAPE, false)?.tag shouldBe "poster"
		movie.shapedImage(CardShape.POSTER, false)?.tag shouldBe "poster"
	}

	test("an episode shows the poster of its series, or its own picture in landscape") {
		val episode = item(BaseItemKind.EPISODE).copy(
			imageTags = mapOf(ImageType.PRIMARY to "frame"),
			seriesId = UUID.randomUUID(),
			seriesPrimaryImageTag = "poster",
			seriesThumbImageTag = "thumb",
		)
		episode.shapedImage(CardShape.POSTER, true)?.tag shouldBe "poster"
		episode.shapedImage(CardShape.LANDSCAPE, false)?.tag shouldBe "frame"
		episode.shapedImage(CardShape.LANDSCAPE, true)?.tag shouldBe "thumb"
	}
})
