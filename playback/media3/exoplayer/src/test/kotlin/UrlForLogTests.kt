package org.jellyfin.playback.media3.exoplayer

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class UrlForLogTests : FunSpec({
	test("the token of the server is left out, the rest helps to find errors") {
		urlForLog("http://demo.test/Videos/1/stream?static=true&ApiKey=secret&tag=2") shouldBe
			"http://demo.test/Videos/1/stream?static=true&ApiKey=…&tag=2"
		urlForLog("http://demo.test/a?api_key=secret") shouldBe "http://demo.test/a?api_key=…"
	}

	test("of another source only the host is told") {
		urlForLog("http://tv.test:8080/live/user/secret/123.ts") shouldBe "http://tv.test:8080/…"
		urlForLog("https://user:secret@tv.test/film.mkv?key=secret") shouldBe "https://tv.test/…"
		urlForLog("film.mkv") shouldBe "?:///…"
	}
})
