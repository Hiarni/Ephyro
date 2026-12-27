package org.jellyfin.androidtv.util.apiclient

import org.jellyfin.sdk.api.client.exception.InvalidStatusException

private const val FORBIDDEN = 403
private const val NOT_FOUND = 404
private const val SERVER_ERROR = 500

/** The server answered that there is nothing to see here for this user: asking again changes nothing. */
val Throwable.isFinalAnswer: Boolean
	get() = (this as? InvalidStatusException)?.status.let { it == FORBIDDEN || it == NOT_FOUND }

/** The server itself decided this, about the account or the code sent. Starting up, or behind a proxy that can not reach it, it did not. */
val Throwable.isRefusal: Boolean
	get() = this is InvalidStatusException && status < SERVER_ERROR
