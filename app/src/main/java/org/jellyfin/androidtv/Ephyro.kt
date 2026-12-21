package org.jellyfin.androidtv

/**
 * Names and places of this app. The Kotlin package stays org.jellyfin.androidtv so changes from
 * the upstream project can still be carried over; the installed app is dev.hiarni.ephyro.
 */
object Ephyro {
	const val NAME = "Ephyro"

	/** How the app introduces itself to the Jellyfin server (shown in the server's device list). */
	const val CLIENT_NAME = "Ephyro for Android TV"

	const val REPOSITORY = "Hiarni/Ephyro"
	const val REPOSITORY_URL = "https://github.com/$REPOSITORY"

	/** The project this app is based on, named in the about screen as the license asks. */
	const val UPSTREAM_URL = "https://github.com/jellyfin/jellyfin-androidtv"
}
