package org.jellyfin.androidtv.ui.playback.external

import kotlinx.serialization.Serializable
import org.jellyfin.sdk.model.api.BaseItemKind

/** What an external player was started with: kept with the activity, as the system may end the app while a film plays elsewhere. */
@Serializable
data class ExternalPlayItem(
	val id: String,
	val mediaSourceId: String?,
	val type: BaseItemKind,
	val runTimeTicks: Long?,
	/** The activity that plays it. */
	val component: String,
)
