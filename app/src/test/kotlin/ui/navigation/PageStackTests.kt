package org.jellyfin.androidtv.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldNotBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.ui.navigation.page.Page
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.navigation.page.PageStack
import org.jellyfin.androidtv.ui.navigation.page.PageStores

class Memory : ViewModel() {
	var cleared = false

	override fun onCleared() {
		cleared = true
	}
}

class PageStackTests : FunSpec({
	/** An activity whose lifecycle the test moves, with the pages of [navigation]. Everything the pages are told goes into [log]. */
	class Setup(val stores: PageStores = PageStores(), var onResume: (String) -> Unit = {}) {
		val log = mutableListOf<String>()
		private val owner = object : LifecycleOwner {
			override val lifecycle = LifecycleRegistry.createUnsafe(this)
		}
		private val activity = mockk<ComponentActivity> { every { lifecycle } returns owner.lifecycle }
		val stack = PageStack(activity, stores, LifecycleRegistry::createUnsafe)

		fun activity(state: Lifecycle.State) {
			owner.lifecycle.currentState = state
		}

		inner class LoggedPage(host: PageHost, val name: String) : Page(host) {
			val memory by memory<Memory>()

			override fun onCreate() { log += "$name created" }
			override fun onShow() { log += "$name shows" }
			override fun onStart() { log += "$name started" }
			override fun onResume() {
				log += "$name resumed"
				onResume(name)
			}
			override fun onPause() { log += "$name paused" }
			override fun onStop() { log += "$name stopped" }
			override fun onHide() { log += "$name hidden" }
			override fun onDestroy() { log += "$name destroyed" }

			@Composable
			override fun Content() = Unit
		}

		fun destination(name: String) = Destination(name) { LoggedPage(it, name) }

		fun top() = stack.pages.last()
		fun page() = top().page as Setup.LoggedPage

		fun logged(block: () -> Unit): List<String> {
			log.clear()
			block()
			return log.toList()
		}
	}

	fun entry(setup: Setup, id: Long, name: String = "page$id") = NavigationEntry(id, setup.destination(name))

	/** With one resumed page. */
	fun Setup.started(): NavigationEntry {
		activity(Lifecycle.State.RESUMED)
		val first = entry(this, 1)
		stack.update(listOf(first))
		top().onComposed()
		return first
	}

	test("a page is created at once and starts when it is composed") {
		val setup = Setup()
		setup.activity(Lifecycle.State.RESUMED)

		setup.logged { setup.stack.update(listOf(entry(setup, 1))) } shouldContainExactly listOf("page1 created", "page1 shows")
		setup.logged { setup.top().onComposed() } shouldContainExactly listOf("page1 started", "page1 resumed")
		setup.page().lifecycle.currentState shouldBe Lifecycle.State.RESUMED
		setup.page().shown.lifecycle.currentState shouldBe Lifecycle.State.RESUMED
	}

	test("the page before pauses and stops before the next one is created") {
		val setup = Setup()
		val first = setup.started()

		setup.logged { setup.stack.update(listOf(first, entry(setup, 2))) } shouldContainExactly
			listOf("page1 paused", "page1 stopped", "page2 created", "page2 shows")
	}

	test("replaced likewise, and it ends once it is faded out") {
		val setup = Setup()
		setup.started()
		val before = setup.top()
		val memory = setup.page().memory

		setup.logged { setup.stack.update(listOf(entry(setup, 2))) } shouldContainExactly
			listOf("page1 paused", "page1 stopped", "page2 created", "page2 shows")
		memory.cleared shouldBe false

		setup.logged { before.onDisposed() } shouldContainExactly listOf("page1 hidden", "page1 destroyed")
		memory.cleared shouldBe true
	}

	test("a covered page stays the same with its view models, but what belongs to the view ends") {
		val setup = Setup()
		val first = setup.started()
		val covered = setup.top()
		val page = setup.page()
		val memory = page.memory
		val shown = page.shown

		setup.stack.update(listOf(first, entry(setup, 2)))
		covered.onDisposed()
		page.lifecycle.currentState shouldBe Lifecycle.State.CREATED
		shown.lifecycle.currentState shouldBe Lifecycle.State.DESTROYED

		setup.logged { setup.stack.update(listOf(first)) } shouldContainExactly listOf("page2 destroyed", "page1 shows")
		setup.logged { setup.top().onComposed() } shouldContainExactly listOf("page1 started", "page1 resumed")
		setup.page() shouldBeSameInstanceAs page
		setup.page().memory shouldBeSameInstanceAs memory
		page.shown.lifecycle.currentState shouldBe Lifecycle.State.RESUMED
	}

	test("Back while the page still fades out goes on with it") {
		val setup = Setup()
		val first = setup.started()
		setup.stack.update(listOf(first, entry(setup, 2)))

		setup.logged { setup.stack.update(listOf(first)) } shouldContainExactly
			listOf("page2 destroyed", "page1 shows", "page1 started", "page1 resumed")
	}

	test("starting over ends every page, also the covered ones") {
		val setup = Setup()
		val first = setup.started()
		val lowest = setup.top()
		setup.stack.update(listOf(first, entry(setup, 2)))
		lowest.onDisposed()
		val second = setup.top().also { it.onComposed() }

		setup.logged { setup.stack.update(listOf(entry(setup, 3))) } shouldContainExactly
			listOf("page2 paused", "page2 stopped", "page1 destroyed", "page3 created", "page3 shows")
		setup.logged { second.onDisposed() } shouldContainExactly listOf("page2 hidden", "page2 destroyed")
	}

	test("the page on show follows the activity, a covered one does not") {
		val setup = Setup()
		val first = setup.started()
		setup.stack.update(listOf(first, entry(setup, 2)))
		setup.top().onComposed()

		setup.logged { setup.activity(Lifecycle.State.CREATED) } shouldContainExactly listOf("page2 paused", "page2 stopped")
		setup.logged { setup.activity(Lifecycle.State.RESUMED) } shouldContainExactly listOf("page2 started", "page2 resumed")
	}

	test("a page that leaves as it resumes ends up stopped") {
		val setup = Setup()
		val first = setup.started()
		setup.onResume = { name -> if (name == "page2") setup.stack.update(listOf(first)) }
		setup.stack.update(listOf(first, entry(setup, 2)))
		val second = setup.top()
		val page = setup.page()

		second.onComposed()

		page.lifecycle.currentState shouldBe Lifecycle.State.CREATED
		setup.top().id shouldBe 1
		setup.top().page?.lifecycle?.currentState shouldBe Lifecycle.State.RESUMED
	}

	test("a new activity gets new pages with the old view models, covered ones only when they are on show again") {
		val old = Setup()
		val first = old.started()
		val second = entry(old, 2)
		val lowest = old.top()
		val lowestMemory = old.page().memory
		old.stack.update(listOf(first, second))
		lowest.onDisposed()
		old.top().onComposed()
		val page = old.page()
		val memory = page.memory

		old.logged { old.activity(Lifecycle.State.DESTROYED) } shouldContainExactly
			listOf("page2 paused", "page2 stopped", "page1 destroyed", "page2 hidden", "page2 destroyed")
		memory.cleared shouldBe false

		val new = Setup(old.stores)
		new.activity(Lifecycle.State.RESUMED)
		val entries = listOf(NavigationEntry(1, new.destination("page1")), NavigationEntry(2, new.destination("page2")))
		new.logged { new.stack.update(entries) } shouldContainExactly listOf("page2 created", "page2 shows")
		new.page() shouldNotBeSameInstanceAs page
		new.page().memory shouldBeSameInstanceAs memory

		new.logged { new.stack.update(entries.take(1)) } shouldContainExactly listOf("page2 destroyed", "page1 created", "page1 shows")
		new.page().memory shouldBeSameInstanceAs lowestMemory
	}

	test("view models of pages that went away without an activity are dropped") {
		val old = Setup()
		old.started()
		val memory = old.page().memory
		old.activity(Lifecycle.State.DESTROYED)

		val new = Setup(old.stores)
		new.activity(Lifecycle.State.CREATED)
		new.stack.update(listOf(entry(new, 7)))

		memory.cleared shouldBe true
	}

	test("the view models go with the activity") {
		val setup = Setup()
		val store = ViewModelStore().apply { put("pages", setup.stores) }
		setup.started()
		val memory = setup.page().memory

		store.clear()

		memory.cleared shouldBe true
	}

	test("nothing happens after the activity is gone") {
		val setup = Setup()
		val first = setup.started()
		setup.activity(Lifecycle.State.DESTROYED)

		setup.logged {
			setup.stack.update(listOf(first, entry(setup, 2)))
			setup.top().onDisposed()
		}.shouldBeEmpty()
	}
})
