package org.jellyfin.androidtv.data.repository

import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import java.util.UUID

private fun library(name: String, type: CollectionType? = CollectionType.MOVIES) =
	BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, collectionType = type, name = name)

@OptIn(ExperimentalCoroutinesApi::class)
class UserViewsRepositoryTests : FunSpec({
	val directory = tempdir()

	class Setup(scope: TestScope, stored: Boolean = true) {
		val owner = MutableStateFlow<String?>("server|${UUID.randomUUID()}")
		val store = ItemListStore({ directory }, { owner.value.takeIf { stored } })
		var answer: () -> List<BaseItemDto> = { emptyList() }
		var requests = 0
		val repository = UserViewsRepositoryImpl(
			loader = { requests++; answer() },
			store = store,
			owner = owner,
			currentOwner = { owner.value },
			scope = kotlinx.coroutines.CoroutineScope(scope.backgroundScope.coroutineContext + UnconfinedTestDispatcher(scope.testScheduler)),
			now = { scope.testScheduler.currentTime + UserViewsRepositoryImpl.FRESH_MS },
		)
	}

	test("a dead server never fails the flow, it is asked again until it answers") {
		runTest {
			val setup = Setup(this, stored = false)
			val movies = library("Movies")
			setup.answer = { if (setup.requests < 3) error("offline") else listOf(movies) }
			setup.repository.views.first() shouldBe listOf(movies)
			setup.requests shouldBe 3
		}
	}

	test("several listeners share one request, also a moment later") {
		runTest {
			val setup = Setup(this, stored = false)
			setup.answer = { listOf(library("Movies")) }
			repeat(3) { setup.repository.views.first() }
			setup.requests shouldBe 1
			setup.repository.refresh()
			setup.requests shouldBe 2
		}
	}

	test("unsupported libraries are left out") {
		runTest {
			val setup = Setup(this, stored = false)
			val movies = library("Movies")
			setup.answer = { listOf(library("Books", CollectionType.BOOKS), movies) }
			setup.repository.views.first() shouldBe listOf(movies)
		}
	}

	test("another user never sees the libraries of the one before") {
		runTest {
			val setup = Setup(this, stored = false)
			setup.answer = { listOf(library("First")) }
			val seen = mutableListOf<List<String?>>()
			backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
				setup.repository.views.collect { views -> seen += views.map { it.name } }
			}
			setup.answer = { error("offline") }
			setup.owner.value = null
			setup.owner.value = "server|other"
			advanceTimeBy(1_000)
			seen shouldBe listOf(listOf("First"))
			setup.repository.knownViews shouldBe emptyList()
			setup.answer = { listOf(library("Second")) }
			advanceTimeBy(5_000)
			seen shouldBe listOf(listOf("First"), listOf("Second"))
		}
	}

	test("the store finds a list again per user and forgets it after a month") {
		runTest {
			var user: String? = "a"
			var time = System.currentTimeMillis()
			fun store() = ItemListStore({ directory }, { user }, { time })
			val item = library("Kept")
			val key = store().key("row").shouldNotBeNull()
			store().write(key, listOf(item))
			// A new store: read from the disk
			store().read(key).shouldNotBeNull().map { it.id } shouldBe listOf(item.id)
			user = "b"
			store().read(store().key("row").shouldNotBeNull()).shouldBeNull()
			user = null
			store().key("row").shouldBeNull()
			store().prune()
			store().read(key).shouldNotBeNull()
			// Written again without a change: still in use
			val used = store().also { it.write(key, listOf(item)) }
			time += ItemListStore.MAX_AGE_MS - 60_000
			used.write(key, listOf(item))
			time += ItemListStore.MAX_AGE_MS - 60_000
			store().prune()
			store().read(key).shouldNotBeNull()
			time += ItemListStore.MAX_AGE_MS
			store().prune()
			store().read(key).shouldBeNull()
		}
	}
})
