package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldNotBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.data.model.AppNotification
import org.jellyfin.androidtv.ui.tv.home.HomeColumnRow
import org.jellyfin.androidtv.ui.tv.home.HomeNotifications
import org.jellyfin.androidtv.ui.tv.home.HomeRowUi
import org.jellyfin.androidtv.ui.tv.home.HomeSpecialRow.NOTIFICATIONS
import org.jellyfin.androidtv.ui.tv.home.HomeSpecialRow.NOW_PLAYING
import org.jellyfin.androidtv.ui.tv.home.HomeSpecialRows

class HomeSpecialRowsTests : FunSpec({
	fun notification(message: String, dismissable: Boolean = true) = AppNotification(message, {}, public = false, dismissable)

	test("built with both special rows, now playing is above the notifications") {
		HomeSpecialRows.order(emptyList(), setOf(NOTIFICATIONS, NOW_PLAYING)) shouldBe listOf(NOW_PLAYING, NOTIFICATIONS)
	}

	test("a special row that appears later goes on top") {
		HomeSpecialRows.order(listOf(NOW_PLAYING), setOf(NOW_PLAYING, NOTIFICATIONS)) shouldBe listOf(NOTIFICATIONS, NOW_PLAYING)
		HomeSpecialRows.order(listOf(NOTIFICATIONS), setOf(NOW_PLAYING, NOTIFICATIONS)) shouldBe listOf(NOW_PLAYING, NOTIFICATIONS)
	}

	test("special rows keep their order while they stay, and leave when they have nothing to show") {
		HomeSpecialRows.order(listOf(NOTIFICATIONS, NOW_PLAYING), setOf(NOW_PLAYING, NOTIFICATIONS)) shouldBe
			listOf(NOTIFICATIONS, NOW_PLAYING)
		HomeSpecialRows.order(listOf(NOTIFICATIONS, NOW_PLAYING), setOf(NOW_PLAYING)) shouldBe listOf(NOW_PLAYING)
		HomeSpecialRows.order(listOf(NOW_PLAYING), emptySet()).shouldBeEmpty()
	}

	test("a special row that left and comes back goes on top again") {
		val withoutNotifications = HomeSpecialRows.order(listOf(NOTIFICATIONS, NOW_PLAYING), setOf(NOW_PLAYING))
		HomeSpecialRows.order(withoutNotifications, setOf(NOW_PLAYING, NOTIFICATIONS)) shouldBe listOf(NOTIFICATIONS, NOW_PLAYING)
	}

	test("the notifications row is only there while there are notifications") {
		HomeNotifications.row(emptyList()).shouldBeNull()
		val row = HomeNotifications.row(listOf(notification("a"), notification("b"))).shouldNotBeNull()
		row.key shouldBe HomeNotifications.ROW_KEY
		row.cards.map { it.message } shouldBe listOf("a", "b")
	}

	test("a card says whether OK dismisses its notification") {
		val notifications = listOf(notification("update", dismissable = true), notification("warning", dismissable = false))
		val cards = HomeNotifications.cards(notifications)
		cards.map { it.dismissable } shouldBe listOf(true, false)
		// The default, as all notifications of the app today
		AppNotification("beta", {}, public = false).dismissable shouldBe true
	}

	test("card keys stay unique when a message comes twice") {
		val keys = HomeNotifications.cards(listOf(notification("a"), notification("b"), notification("a"))).map { it.key }
		keys.toSet().size shouldBe 3
		keys[0] shouldBe "a"
		keys[1] shouldBe "b"
	}

	test("the column has the special rows in their order on top of the sections") {
		val column = HomeNotifications.column(
			order = listOf(NOW_PLAYING, NOTIFICATIONS),
			// Nothing plays: only the notifications are there
			specialRows = { if (it == NOTIFICATIONS) "notifications" else null },
			sections = listOf("row-0", "row-1"),
		)
		column shouldBe listOf("notifications", "row-0", "row-1")
	}

	test("a section update keeps the notifications row, only a change of the notifications builds it anew") {
		fun section(key: String) = mockk<HomeRowUi> { every { this@mockk.key } returns key }
		runTest {
			val sections = MutableStateFlow<List<HomeColumnRow>>(emptyList())
			val notifications = MutableStateFlow(listOf(notification("beta")))
			val emitted = mutableListOf<List<HomeColumnRow>>()
			backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
				HomeNotifications.columnRows(sections, notifications).toList(emitted)
			}

			sections.value = listOf(section("row-0"))
			sections.value = listOf(section("row-0"), section("row-1"))
			emitted.map { rows -> rows.map { it.key } } shouldBe listOf(
				listOf(HomeNotifications.ROW_KEY),
				listOf(HomeNotifications.ROW_KEY, "row-0"),
				listOf(HomeNotifications.ROW_KEY, "row-0", "row-1"),
			)
			emitted[1][0] shouldBeSameInstanceAs emitted[0][0]
			emitted[2][0] shouldBeSameInstanceAs emitted[0][0]

			notifications.value = listOf(notification("beta"), notification("update"))
			emitted.last()[0] shouldNotBeSameInstanceAs emitted[0][0]
			notifications.value = emptyList()
			emitted.last().map { it.key } shouldBe listOf("row-0", "row-1")
		}
	}
})
