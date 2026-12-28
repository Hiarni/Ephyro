package org.jellyfin.androidtv.ui.playback.external

import kotlinx.serialization.Serializable
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.util.sdk.forUser
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.extensions.ticks
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import kotlin.time.Duration.Companion.milliseconds

/** What an external player was started with: kept with the activity, as the system may end the app while a film plays elsewhere. */
@Serializable
data class ExternalPlayItem(
	val id: String,
	val mediaSourceId: String?,
	val type: BaseItemKind,
	val runTimeTicks: Long?,
	/** The activity that plays it. */
	val component: String,
	/** The account it plays for. */
	val serverId: String?,
	val userId: String?,
	/** When it was started, in the time since the device booted. */
	val startedAt: Long,
	/** Where it was started. */
	val startTicks: Long,
	/** It was watched before. */
	val played: Boolean = false,
) {
	/** Whether [result] is worth a report when it comes at [now], see [ExternalPlayResult.Success.tellsAnything]. */
	fun isTold(result: ExternalPlayResult.Success, now: Long): Boolean =
		result.tellsAnything(open = (now - startedAt).milliseconds, left = runTimeTicks?.minus(startTicks)?.ticks)
}

/**
 * The client to report with, always for the account that started this: after the system ended the app another one may be signed in,
 * or none until somebody chooses. Null when that account is gone.
 */
fun ExternalPlayItem.apiOfAccount(api: ApiClient, session: Session?, accounts: AuthenticationStore, jellyfin: Jellyfin, device: DeviceInfo): ApiClient? {
	val server = serverId?.toUUIDOrNull() ?: return api
	val user = userId?.toUUIDOrNull() ?: return api
	if (session?.serverId == server && session.userId == user) return api

	return jellyfin.createApi(
		baseUrl = accounts.getServer(server)?.address ?: return null,
		accessToken = accounts.getUser(server, user)?.accessToken ?: return null,
		deviceInfo = device.forUser(user),
	)
}
