package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageEvent
import org.jellyfin.androidtv.data.repository.CustomMessageRepositoryImpl
import java.util.UUID

class CustomMessageTests : FunSpec({
	val itemA = CustomMessage.RefreshCurrentItem(UUID.randomUUID())
	val itemB = CustomMessage.RefreshCurrentItem(UUID.randomUUID())

	test("the same message pushed twice is two events") {
		val repository = CustomMessageRepositoryImpl()
		repository.pushMessage(itemA)
		val first = repository.message.value
		repository.pushMessage(CustomMessage.RefreshCurrentItem(itemA.itemId))

		(repository.message.value === first) shouldBe false
		repository.message.value?.message shouldBe itemA
	}

	test("an event replayed on resume is handled once") {
		val a = CustomMessageEvent(itemA)
		val b = CustomMessageEvent(itemB)

		// The state flow hands its current event to every new collection, that is on every resume
		flowOf(a, a, b, b, b).unhandledSince(null).toList() shouldBe listOf(itemA, itemB)
	}

	test("the event from before the screen registered is not handled") {
		val old = CustomMessageEvent(itemA)
		val new = CustomMessageEvent(itemB)

		flowOf(null, old, old).unhandledSince(old).toList() shouldBe emptyList()
		flowOf(old, new).unhandledSince(old).toList() shouldBe listOf(itemB)
	}

	test("a message pushed again after it was handled is handled again") {
		val message = CustomMessage.RefreshCurrentItem(UUID.randomUUID())
		val first = CustomMessageEvent(message)
		val again = CustomMessageEvent(message)

		val handled = flowOf(first, first, again).unhandledSince(null).toList()
		handled.size shouldBe 2
		handled[1] shouldBeSameInstanceAs message
	}
})
