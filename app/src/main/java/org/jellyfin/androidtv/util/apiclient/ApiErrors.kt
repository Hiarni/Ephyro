package org.jellyfin.androidtv.util.apiclient

import org.jellyfin.sdk.api.client.exception.InvalidStatusException

private const val FORBIDDEN = 403
private const val NOT_FOUND = 404

/** The server answered that there is nothing to see here for this user: asking again changes nothing. */
val Throwable.isFinalAnswer: Boolean
	get() = (this as? InvalidStatusException)?.status.let { it == FORBIDDEN || it == NOT_FOUND }
