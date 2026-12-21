package org.jellyfin.androidtv.ui.itemhandling

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

class RowItemDiffTests : FunSpec({
	fun userData(position: Long) = UserItemDataDto(
		playbackPositionTicks = position,
		playCount = 0,
		isFavorite = false,
		played = false,
		key = "",
		itemId = UUID.randomUUID(),
	)

	test("an item whose progress changed is the same row item, but not the same content") {
		val id = UUID.randomUUID()
		val before = BaseItemDtoBaseRowItem(BaseItemDto(id = id, type = BaseItemKind.MOVIE, userData = userData(10)))
		val after = BaseItemDtoBaseRowItem(BaseItemDto(id = id, type = BaseItemKind.MOVIE, userData = userData(20)))

		isSameRowItem(before, after) shouldBe true
		(before == after) shouldBe false
	}

	test("different items are different row items") {
		val a = BaseItemDtoBaseRowItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE))
		val b = BaseItemDtoBaseRowItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE))

		isSameRowItem(a, b) shouldBe false
	}

	test("objects without an item id fall back to equality") {
		isSameRowItem("a", "a") shouldBe true
		isSameRowItem("a", "b") shouldBe false
	}
})
