package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.playback.nextup.FILMS_PER_REQUEST
import org.jellyfin.androidtv.ui.playback.nextup.nextFilmPart
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.time.LocalDateTime
import java.util.UUID

class NextFilmPartTests : FunSpec({
	fun film(name: String, year: Int?, series: String? = "7", tmdb: String? = name) = BaseItemDto(
		id = UUID.randomUUID(),
		type = BaseItemKind.MOVIE,
		name = name,
		premiereDate = year?.let { LocalDateTime.of(it, 5, 1, 0, 0) },
		providerIds = mapOf("Tmdb" to tmdb, "TmdbCollection" to series),
	)

	val requests = mutableListOf<GetItemsRequest>()
	beforeTest { requests.clear() }

	/** What the server answers: the films from the asked day on, the oldest first. */
	suspend fun next(film: BaseItemDto, vararg library: BaseItemDto) = nextFilmPart(film) { request ->
		requests += request
		library.filter { it.premiereDate?.isBefore(request.minPremiereDate) == false }
			.sortedBy { it.premiereDate }
			.drop(request.startIndex ?: 0)
			.take(request.limit!!)
	}

	val one = film("One", 2001)
	val two = film("Two", 2004)
	val three = film("Three", 2009)
	val other = film("Other", 2003, series = "8")
	val alone = film("Alone", 2002, series = null)

	test("the part that came out next follows, the last one has none") {
		next(one, three, other, two, one, alone) shouldBe two
		next(two, three, other, two, one, alone) shouldBe three
		next(three, three, other, two, one, alone) shouldBe null
	}

	test("a film without a series or a date asks for nothing") {
		next(alone, one, two) shouldBe null
		next(film("Empty", 2001, series = ""), one, two) shouldBe null
		next(film("Undated", null), one, two) shouldBe null
		requests.shouldBeEmpty()
	}

	test("another copy of the film and parts without a file are passed over") {
		val copy = film("One", 2002)
		next(one, one, copy, two.copy(locationType = LocationType.VIRTUAL), three) shouldBe three
	}

	test("a large library is read page by page until the part is found") {
		val library = List(FILMS_PER_REQUEST) { film("F$it", 2002, series = null) } + one + two
		next(one, *library.toTypedArray()) shouldBe two
		requests.map { it.startIndex } shouldBe listOf(0, FILMS_PER_REQUEST)
	}
})
