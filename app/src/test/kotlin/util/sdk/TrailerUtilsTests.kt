package org.jellyfin.androidtv.util.sdk

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class TrailerUtilsTests : FunSpec({
	val full = "https://www.youtube.com/watch?v=abcdefghijk"

	test("addresses of YouTube get the form every app knows") {
		TrailerUtils.trailerUrl("http://youtube.com/watch?v=abcdefghijk") shouldBe full
		TrailerUtils.trailerUrl("https://m.YouTube.com/watch?feature=share&v=abcdefghijk&t=3") shouldBe full
		TrailerUtils.trailerUrl(full) shouldBe full
	}

	test("everything else stays as it is") {
		for (url in listOf(
			"https://www.youtube.com/watch?v=short",
			"https://www.youtube.com/playlist?list=abc",
			"https://vimeo.com/123?v=abcdefghijk",
			"https://notyoutube.com/watch?v=abcdefghijk",
			"kein link mit leerzeichen",
			"",
		)) TrailerUtils.trailerUrl(url) shouldBe url
	}

	test("the chosen app only while it is installed") {
		val installed = listOf(TrailerUtils.TrailerPlayer("a.b", "A"))
		TrailerUtils.chosenPlayer("a.b", installed) shouldBe "a.b"
		TrailerUtils.chosenPlayer("c.d", installed).shouldBeNull()
		TrailerUtils.chosenPlayer("", installed).shouldBeNull()
		TrailerUtils.chosenPlayer(TrailerUtils.PLAYER_ASK, installed).shouldBeNull()
	}
})
