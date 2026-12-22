package org.jellyfin.androidtv.ui.tv.home

import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.data.model.AppNotification

/** The rows the home screen shows above its sections while they have something to show, in the order they are built. */
enum class HomeSpecialRow {
	NOW_PLAYING,
	NOTIFICATIONS,
}

object HomeSpecialRows {
	/**
	 * The order of the [present] special rows, given their [previous] order: as in the leanback home screen every row
	 * goes on top when it appears, so one that comes later is above the others; built together, "Now playing" is on top.
	 */
	fun order(previous: List<HomeSpecialRow>, present: Set<HomeSpecialRow>): List<HomeSpecialRow> {
		val added = HomeSpecialRow.entries.filter { it in present && it !in previous }
		return added + previous.filter { it in present }
	}
}

/** One card of the notifications row. */
@Immutable
class NotificationCard(
	val key: String,
	val notification: AppNotification,
) {
	val message: String get() = notification.message
	val dismissable: Boolean get() = notification.dismissable
}

/** The notifications row of the home screen; it is only there while there are notifications. */
@Immutable
class HomeNotificationsRow(override val key: String, val cards: List<NotificationCard>) : HomeColumnRow

object HomeNotifications {
	const val ROW_KEY = "notifications"

	/** Cards for the [notifications], keyed by their message (a message twice gets its position appended). */
	fun cards(notifications: List<AppNotification>): List<NotificationCard> {
		val keys = HashSet<String>()
		return notifications.mapIndexed { index, notification ->
			val key = if (keys.add(notification.message)) notification.message else "${notification.message}#$index"
			NotificationCard(key, notification)
		}
	}

	/** The row for the [notifications], or null without any: the row then leaves the screen. */
	fun row(notifications: List<AppNotification>): HomeNotificationsRow? =
		if (notifications.isEmpty()) null else HomeNotificationsRow(ROW_KEY, cards(notifications))

	/**
	 * The rows of the home screen: the special rows in [order] on top, then the [sections]. [specialRows] gives the row
	 * of a special row, null while it has nothing to show.
	 */
	fun <T : Any> column(
		order: List<HomeSpecialRow>,
		specialRows: (HomeSpecialRow) -> T?,
		sections: List<T>,
	): List<T> = order.mapNotNull(specialRows) + sections
}
