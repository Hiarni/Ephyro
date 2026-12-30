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
	}

	test("intros asked for ahead are used for one start") {
		with(Harness()) {
			intros.prepare(scope, film)
			intros.prepare(scope, film)
			intros.take(film) shouldBe listOf(intro)
			asked shouldBe listOf(film)
			intros.take(film) shouldBe listOf(intro)
			asked shouldBe listOf(film, film)
		}
	}

	test("those of another film, another user or a while ago are asked for again") {
		with(Harness()) {
			intros.prepare(scope, other)
			intros.take(film)
			asked.last() shouldBe film

			intros.prepare(scope, film)
			owner = "second"
			intros.take(film)
			asked.count { it == film } shouldBe 3

			intros.prepare(scope, film)
			clock += 6.minutes
			intros.take(film)
			asked.count { it == film } shouldBe 5
		}
	}

	test("a request that failed or ended with its page is made once more") {
		with(Harness()) {
			var failures = 1
			answer = { if (failures-- > 0) error("no server") else listOf(intro) }
			intros.prepare(scope, film)
			intros.take(film) shouldBe listOf(intro)

			var waiting = true
			answer = { if (waiting) awaitCancellation() else listOf(intro) }
			intros.prepare(scope, film)
			while (synchronized(asked) { asked.size } < 3) Thread.sleep(1)
			waiting = false
			scope.cancel()
			intros.take(film) shouldBe listOf(intro)
		}
	}

	test("without a server the start learns of it") {
		with(Harness({ error("no server") })) {
			intros.prepare(scope, film)
			shouldThrow<IllegalStateException> { intros.take(film) }
		}
	}
})
