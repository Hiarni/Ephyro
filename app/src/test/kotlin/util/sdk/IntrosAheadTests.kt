package org.jellyfin.androidtv.util.sdk

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class IntrosAheadTests : FunSpec({
	val (film, other) = List(2) { UUID.randomUUID() }
	val intro = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.VIDEO)

	class Harness(var answer: suspend (UUID) -> List<BaseItemDto> = { listOf(intro) }) {
		val asked = mutableListOf<UUID>()
		var owner = "first"
		val clock = TestTimeSource()
		val scope = CoroutineScope(Job())
		val intros = IntrosAhead({ owner }, clock) { id ->
			synchronized(asked) { asked += id }
			answer(id)
		}

		/** The request runs in the background: only once it is made the test goes on. */
		fun prepare(id: UUID) {
			val before = synchronized(asked) { asked.size }
			intros.prepare(scope, id)
			while (synchronized(asked) { asked.size } == before) Thread.sleep(1)
		}
	}

	test("intros asked for ahead are used for one start") {
		with(Harness()) {
			prepare(film)
			intros.prepare(scope, film)
			intros.take(film) shouldBe listOf(intro)
			asked shouldBe listOf(film)
			intros.take(film) shouldBe listOf(intro)
			asked shouldBe listOf(film, film)
		}
	}

	test("those of another film, another user or a while ago are asked for again") {
		with(Harness()) {
			prepare(other)
			intros.take(film)
			asked.last() shouldBe film

			prepare(film)
			owner = "second"
			intros.take(film)
			asked.count { it == film } shouldBe 3

			prepare(film)
			clock += 6.minutes
			intros.take(film)
			asked.count { it == film } shouldBe 5
		}
	}

	test("a request that failed or ended with its page is made once more") {
		with(Harness()) {
			var failures = 1
			answer = { if (failures-- > 0) error("no server") else listOf(intro) }
			prepare(film)
			intros.take(film) shouldBe listOf(intro)

			var waiting = true
			answer = { if (waiting) awaitCancellation() else listOf(intro) }
			prepare(film)
			waiting = false
			scope.cancel()
			intros.take(film) shouldBe listOf(intro)
		}
	}

	test("without a server the start learns of it") {
		with(Harness({ error("no server") })) {
			prepare(film)
			shouldThrow<IllegalStateException> { intros.take(film) }
		}
	}
})
