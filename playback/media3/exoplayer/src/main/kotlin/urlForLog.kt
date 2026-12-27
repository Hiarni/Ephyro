package org.jellyfin.playback.media3.exoplayer

private val token = Regex("(?i)(ApiKey|api_key)=[^&]*")

/**
 * [url] without what must not be in a log: the access token of the server, and of any other source (IPTV, .strm files) all but
 * the host, as user and password can be anywhere in it.
 */
internal fun urlForLog(url: String): String {
	if (token.containsMatchIn(url)) return url.replace(token, "$1=…")
	val address = url.substringAfter("://", "").takeWhile { it !in "/?#" }.substringAfterLast('@')
	return "${url.substringBefore("://", "").ifEmpty { "?" }}://$address/…"
}
