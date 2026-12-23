package org.jellyfin.androidtv.ui.navigation

import org.jellyfin.androidtv.ui.navigation.page.Page
import org.jellyfin.androidtv.ui.navigation.page.PageHost

/** A page of the app with everything it is opened with, see [Destinations]. [name] is for the log. */
class Destination(
	private val name: String,
	val open: (PageHost) -> Page,
) {
	override fun toString() = name
}
