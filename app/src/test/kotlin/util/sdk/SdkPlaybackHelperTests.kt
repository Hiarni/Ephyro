package org.jellyfin.androidtv.util.sdk

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import java.util.UUID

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
})
