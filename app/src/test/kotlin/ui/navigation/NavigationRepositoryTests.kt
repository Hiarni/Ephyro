package org.jellyfin.androidtv.ui.navigation

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeUnique
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class NavigationRepositoryTests : FunSpec({
	val home = Destination("home") { error("not opened here") }
	val film = Destination("film") { error("not opened here") }
	val player = Destination("player") { error("not opened here") }

	fun NavigationRepository.names() = backStack.value.map { it.destination.toString() }

	test("it starts with the home screen and nothing to go back to") {
		val navigation = NavigationRepositoryImpl(home)

		navigation.names() shouldContainExactly listOf("home")
		navigation.canGoBack shouldBe false
	}

	test("pages lie above each other and Back takes the top one away") {
		val navigation = NavigationRepositoryImpl(home)
		navigation.navigate(film)
		navigation.navigate(player)
		navigation.names() shouldContainExactly listOf("home", "film", "player")

		navigation.goBack() shouldBe true
		navigation.names() shouldContainExactly listOf("home", "film")
	}

	test("Back on the lowest page changes nothing") {
		val navigation = NavigationRepositoryImpl(home)
		val before = navigation.backStack.value

		navigation.goBack() shouldBe false
		navigation.backStack.value shouldBe before
	}

	test("replacing puts the page in place of the one on show, also of the lowest") {
		val navigation = NavigationRepositoryImpl(home)
		navigation.navigate(film)
		navigation.navigate(player, replace = true)
		navigation.names() shouldContainExactly listOf("home", "player")

		navigation.reset(film)
		navigation.navigate(player, replace = true)
		navigation.names() shouldContainExactly listOf("player")
		navigation.canGoBack shouldBe false
	}

	test("leaving goes back, or home when the page was opened from outside") {
		val navigation = NavigationRepositoryImpl(home)
		navigation.navigate(film)
		navigation.leave()
		navigation.names() shouldContainExactly listOf("home")

		navigation.reset(player)
		navigation.leave()
		navigation.names() shouldContainExactly listOf("home")
	}

	test("starting over drops every page, and the home screen is a new one") {
		val navigation = NavigationRepositoryImpl(home)
		val first = navigation.backStack.value.single()
		navigation.navigate(film)

		navigation.reset()

		navigation.names() shouldContainExactly listOf("home")
		navigation.backStack.value.single() shouldNotBe first
	}

	test("the same page opened twice is two pages") {
		val navigation = NavigationRepositoryImpl(home)
		navigation.navigate(film)
		navigation.navigate(film)

		navigation.backStack.value.map { it.id }.shouldBeUnique()
	}
})
