package org.jellyfin.androidtv.util.sdk

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.extensions.inWholeTicks
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.jellyfin.sdk.api.client.exception.InvalidStatusException

class SdkPlaybackHelperTests : FunSpec({
	val (first, second, third) = List(3) { UUID.randomUUID() }
	val all = listOf(first, second, third)

	test("titles that are all gone play nothing") {
		startIndexOf(all, emptyList(), null).shouldBeNull()
		startIndexOf(all, emptyList(), 2).shouldBeNull()
	}

	test("no titles asked for play nothing, whatever the server answers") {
		startIndexOf(emptyList(), all, null).shouldBeNull()
	}

	test("playback starts at the title asked for, also when others are missing") {
		startIndexOf(all, all, null) shouldBe 0
		startIndexOf(all, all, 2) shouldBe 2
		startIndexOf(all, listOf(second, third), 2) shouldBe 1
	}

	test("playback starts with the first one left when the title asked for is gone or never was") {
		startIndexOf(all, listOf(first, third), 1) shouldBe 0
		startIndexOf(all, all, 7) shouldBe 0
	}

	test("intros play before a film from the start, whatever the preroll of the settings") {
		fun film(position: Duration?) = BaseItemDto(
			id = first,
			type = BaseItemKind.MOVIE,
			userData = position?.let {
				UserItemDataDto(playbackPositionTicks = it.inWholeTicks, playCount = 0, isFavorite = false, played = false, key = "", itemId = first)
			},
		)
		for (preroll in listOf(0.seconds, 10.seconds)) {
			introsBefore(film(null), preroll) shouldBe true
			introsBefore(film(0.seconds), preroll) shouldBe true
			introsBefore(film(60.seconds), preroll) shouldBe false
			introsBefore(film(null).copy(type = BaseItemKind.EPISODE), preroll) shouldBe false
		}
		// Saved within the preroll: it starts at the beginning
		introsBefore(film(4.seconds), 10.seconds) shouldBe true
	}

	fun episode(id: UUID, vararg versions: UUID, parts: Int? = null) = BaseItemDto(
		id = id,
		type = BaseItemKind.EPISODE,
		partCount = parts,
		mediaSources = versions.map { version -> mockk<MediaSourceInfo> { every { this@mockk.id } returns version.toString().replace("-", "") } },
	)

	test("an episode brings those after it along") {
		val list = listOf(episode(first, first), episode(second), episode(third))
		episodeQueue(list[0]) { list } shouldBe list
	}

	test("the chosen version of an episode plays, not the main one the server answers with") {
		val main = UUID.randomUUID()
		val chosen = episode(first, first, main)
		// Answers with the main version
		episodeQueue(chosen) { listOf(episode(main), episode(second)) }.map { it.id } shouldBe listOf(first, second)
		// Does not know other versions
		episodeQueue(chosen) { id -> if (id == main) listOf(episode(main), episode(second)) else emptyList() }
			.map { it.id } shouldBe listOf(first, second)
		// Knows neither
		episodeQueue(chosen) { emptyList() } shouldBe listOf(chosen)
	}

	test("a long list from the remote control is loaded in parts and keeps its order") {
		val ids = List(250) { UUID.randomUUID() }
		val sizes = mutableListOf<Int>()
		// The server answers in its own order and does not know one of them
		val found = itemsById(ids) { some -> sizes += some.size; some.filter { it != ids[7] }.reversed().map { BaseItemDto(id = it, type = BaseItemKind.AUDIO) } }
		sizes shouldBe listOf(100, 100, 50)
		found.map { it.id } shouldBe ids - ids[7]
	}

	test("of a list that is too long the titles from the chosen one on play") {
		val ids = List(10) { UUID.randomUUID() }
		idsToPlay(ids, 3, 10) shouldBe ids
		idsToPlay(ids, null, 4) shouldBe ids.take(4)
		idsToPlay(ids, 3, 4) shouldBe ids.subList(3, 7)
		idsToPlay(ids, 9, 4) shouldBe ids.takeLast(4)
		idsToPlay(ids, 99, 4) shouldBe ids.takeLast(4)
	}

	test("a title whose further files can not be asked for keeps none of the others from starting") {
		val part = episode(UUID.randomUUID())
		val list = listOf(episode(first, parts = 2), episode(second, parts = 2), episode(third))
		list.withParts { if (it.id == second) throw InvalidStatusException(404) else listOf(part) }
			.map { it.id } shouldBe listOf(first, part.id, second, third)
	}

	test("every file of an episode is queued behind it") {
		val (partA, partB) = List(2) { episode(UUID.randomUUID()) }
		val list = listOf(episode(first, parts = 3), episode(second), episode(third, parts = 1))
		val asked = mutableListOf<UUID>()
		list.withParts { asked += it.id; listOf(partA, partB) }.map { it.id } shouldBe listOf(first, partA.id, partB.id, second, third)
		asked shouldBe listOf(first)
		// Listed already by whoever asked for the titles
		(list + partA).withParts { listOf(partA, partB) }.count { it.id == partA.id } shouldBe 1
	}
})
