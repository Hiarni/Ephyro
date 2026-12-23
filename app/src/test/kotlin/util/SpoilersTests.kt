package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class SpoilersTests : FunSpec({
	val series = UUID.randomUUID()
	fun item(type: BaseItemKind, played: Boolean? = false) =
		BaseItemDto(id = UUID.randomUUID(), type = type, userData = played?.let { userData(played = it) })

	fun preferences(on: Boolean) = mockk<UserPreferences> { every { this@mockk[UserPreferences.hideSpoilers] } returns on }

	test("only episodes not watched yet are spoilers") {
		item(BaseItemKind.EPISODE).isSpoiler shouldBe true
		item(BaseItemKind.EPISODE, played = null).isSpoiler shouldBe true
		item(BaseItemKind.EPISODE, played = true).isSpoiler shouldBe false
		item(BaseItemKind.MOVIE).isSpoiler shouldBe false
	}

	test("nothing is hidden while the setting is off") {
		preferences(on = false).hidesSpoilersOf(item(BaseItemKind.EPISODE)) shouldBe false
		preferences(on = true).hidesSpoilersOf(item(BaseItemKind.EPISODE)) shouldBe true
		preferences(on = true).hidesSpoilersOf(item(BaseItemKind.SEASON)) shouldBe false
		preferences(on = true).hidesSpoilersOf(null) shouldBe false
	}

	test("the picture comes from the series, in the card's shape first") {
		val episode = item(BaseItemKind.EPISODE).copy(
			seriesId = series,
			seriesPrimaryImageTag = "poster",
			parentThumbItemId = series,
			parentThumbImageTag = "thumb",
		)
		episode.spoilerFreeImage(wide = true)?.tag shouldBe "thumb"
		episode.spoilerFreeImage(wide = false)?.tag shouldBe "poster"
		episode.copy(parentThumbItemId = null).spoilerFreeImage(wide = true)?.tag shouldBe "poster"
		item(BaseItemKind.EPISODE).spoilerFreeImage(wide = true) shouldBe null
	}
})
