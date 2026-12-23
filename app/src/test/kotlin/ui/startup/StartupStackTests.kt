package org.jellyfin.androidtv.ui.startup

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.util.UUID

class StartupStackTests : FunSpec({
	val home = StartupPage.Users(UUID(0, 1))
	val other = StartupPage.Users(UUID(0, 2))
	fun StartupStack.shown() = entries.value.map { it.page }

	test("nothing is shown before it is known where to start") {
		val stack = StartupStack()
		stack.shown().shouldBeEmpty()
		stack.back() shouldBe false
	}

	test("Back goes from signing in over the users to the servers, and then leaves the app") {
		val stack = StartupStack()
		stack.reset(StartupPage.Servers)
		stack.show(home)
		stack.show(StartupPage.Login(home.serverId, "Mara"))

		stack.back() shouldBe true
		stack.current shouldBe home
		stack.back() shouldBe true
		stack.current shouldBe StartupPage.Servers
		stack.back() shouldBe false
		stack.current shouldBe StartupPage.Servers
	}

	test("Back from a server that was just added does not ask for its address again") {
		val stack = StartupStack()
		stack.reset(home)
		stack.show(StartupPage.Servers)
		stack.show(StartupPage.AddServer)
		stack.replace(other)

		stack.shown() shouldContainExactly listOf(home, StartupPage.Servers, other)
	}

	test("signed in there is no way back to the users") {
		val stack = StartupStack()
		stack.reset(home)
		stack.show(StartupPage.Login(home.serverId, null))
		stack.reset(StartupPage.Splash)

		stack.shown() shouldContainExactly listOf(StartupPage.Splash)
		stack.back() shouldBe false
	}

	test("the same page is not opened twice in a row") {
		val stack = StartupStack()
		stack.reset(home)
		val first = stack.entries.value
		stack.show(home)
		stack.reset(home)
		stack.entries.value shouldBe first
	}

	test("a second visit of a page is told apart from the first") {
		val stack = StartupStack()
		stack.reset(home)
		stack.show(StartupPage.Servers)
		stack.show(home)
		stack.entries.value.first().id shouldNotBe stack.entries.value.last().id
	}
})
