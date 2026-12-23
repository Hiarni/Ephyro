package org.jellyfin.androidtv.util.sdk

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.java.KoinJavaComponent
import java.net.URI
import java.net.URISyntaxException

object TrailerUtils {
	private const val YOUTUBE_HOST = "youtube.com"
	private const val YOUTUBE_ID_PARAMETER = "v"
	// With www: SmartTube and other apps only register the full host
	private const val YOUTUBE_URL = "https://www.youtube.com/watch?v="
	private const val YOUTUBE_ID_LENGTH = 11
	private const val FRAMEWORK_STUB_PACKAGE = "com.android.tv.frameworkpackagestubs"
	private const val FIRE_TV_INTENT_SUPPORT = "com.amazon.tv.intentsupport"

	@JvmStatic
	fun getExternalTrailerIntent(src: String): Intent = Intent(Intent.ACTION_VIEW, trailerUrl(src).toUri())

	/** Addresses of YouTube in the one form every app knows, all others as they are. */
	internal fun trailerUrl(src: String): String {
		val uri = try {
			URI(src)
		} catch (_: URISyntaxException) {
			return src
		}
		val host = uri.host?.lowercase() ?: return src
		if (host != YOUTUBE_HOST && !host.endsWith(".$YOUTUBE_HOST")) return src
		val id = uri.rawQuery.orEmpty().split('&')
			.firstOrNull { it.startsWith("$YOUTUBE_ID_PARAMETER=") }
			?.substringAfter('=')
		return if (id?.length == YOUTUBE_ID_LENGTH) "$YOUTUBE_URL$id" else src
	}

	/** The app of the setting [player], null for the default app: none chosen, or no longer installed. */
	internal fun chosenPlayer(player: String, installed: List<TrailerPlayer>): String? =
		player.takeIf { it.isNotEmpty() && it != PLAYER_ASK && installed.any { app -> app.packageName == it } }

	/** Trailer player setting: ask every time instead of using the default app */
	const val PLAYER_ASK = "ask"

	@JvmStatic
	fun getExternalTrailerIntent(context: Context, item: BaseItemDto): Intent? {
		val intent = item.remoteTrailers.orEmpty()
			.mapNotNull { it.url?.let(::getExternalTrailerIntent) }
			.firstOrNull {
				val component = it.resolveActivity(context.packageManager)

				// Check if there is an activity to handle the intent
				// exclude the FrameworkPackageStubs module, which only displays a message
				// that there is no app to open the intent
				component != null && component.packageName != FRAMEWORK_STUB_PACKAGE
			} ?: return null

		// The app chosen in the settings, if it is still installed and can open the trailer
		val player = KoinJavaComponent.get<UserPreferences>(UserPreferences::class.java)[UserPreferences.trailerPlayer]
		if (player == PLAYER_ASK) return Intent.createChooser(intent, null)
		if (player.isEmpty()) return intent
		return chosenPlayer(player, trailerPlayers(context, intent))?.let { Intent(intent).setPackage(it) } ?: intent
	}

	data class TrailerPlayer(val packageName: String, val label: String)

	/** Apps that can open a YouTube trailer, for the trailer player setting */
	@JvmStatic
	fun trailerPlayers(context: Context): List<TrailerPlayer> =
		trailerPlayers(context, Intent(Intent.ACTION_VIEW, "${YOUTUBE_URL}dQw4w9WgXcQ".toUri()))

	private fun trailerPlayers(context: Context, intent: Intent): List<TrailerPlayer> {
		val packageManager = context.packageManager
		return packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
			.map { info ->
				val packageName = info.activityInfo.packageName
				// Some system helpers have no label of their own and show their class name, use the app's name then
				val label = info.loadLabel(packageManager).toString().takeUnless { it.contains('.') && !it.contains(' ') }
					?: packageManager.getApplicationLabel(info.activityInfo.applicationInfo).toString()
						.takeUnless { it.contains('.') && !it.contains(' ') }
					// Fire TV's own helper that hands links on to the YouTube app of the system
					?: if (packageName == FIRE_TV_INTENT_SUPPORT) "Fire TV" else packageName
				packageName to label
			}
			.filter { (packageName, _) -> packageName != FRAMEWORK_STUB_PACKAGE && packageName != context.packageName }
			.distinctBy { it.first }
			.map { (packageName, label) -> TrailerPlayer(packageName, label) }
			.sortedBy { it.label.lowercase() }
	}

	@JvmStatic
	fun hasPlayableTrailers(context: Context, item: BaseItemDto): Boolean {
		// Local trailer
		if (item.localTrailerCount != null && item.localTrailerCount!! > 0) return true

		// External trailer
		if (getExternalTrailerIntent(context, item) != null) return true

		// No trailer found
		return false
	}
}
