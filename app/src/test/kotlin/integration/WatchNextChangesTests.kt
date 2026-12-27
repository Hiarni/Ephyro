package org.jellyfin.androidtv.integration

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

class WatchNextChangesTests : FunSpec({
	val watched = LocalDateTime.of(2026, 12, 20, 20, 0)

	fun item(lastPlayed: LocalDateTime? = null) = UUID.randomUUID().let { id ->
		BaseItemDto(
			id = id,
			type = BaseItemKind.EPISODE,
			userData = UserItemDataDto(
				playbackPositionTicks = 0, playCount = 0, isFavorite = false, played = false, key = "", itemId = id, lastPlayedDate = lastPlayed,
			),
		)
	}

	fun entry(id: Long, item: BaseItemDto, removed: Boolean = false, continues: Boolean = false, engaged: Instant = watched.toInstant(ZoneOffset.UTC)) =
		WatchNextEntry(id, item.id.toString(), removed, continues, engaged)

	fun changes(entries: List<WatchNextEntry>, vararg items: BaseItemDto) = watchNextChanges(entries, items.toList(), ZoneOffset.UTC)

	test("what the user took out of the row stays out until it is watched again") {
		val next = item()
		changes(listOf(entry(1, next, removed = true)), next) shouldBe WatchNextChanges(emptyList(), emptyList())

		val started = item(watched)
		changes(listOf(entry(1, started, removed = true, continues = true)), started) shouldBe WatchNextChanges(emptyList(), emptyList())

		val again = item(watched.plusDays(1))
		changes(listOf(entry(1, again, removed = true, continues = true)), again) shouldBe WatchNextChanges(listOf(1), listOf(again))
	}

	test("new items come, old ones go, a started one is renewed and the rest keeps its place") {
		val gone = item()
		val kept = item()
		val started = item(watched)
		val new = item()
		changes(listOf(entry(1, gone), entry(2, kept), entry(3, started, continues = true)), kept, started, new) shouldBe
			WatchNextChanges(listOf(1, 3), listOf(started, new))
	}
})
