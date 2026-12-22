package org.jellyfin.androidtv.constant

import java.util.UUID

sealed interface CustomMessage {
	/** The item [itemId] changed on the server (favorite, played): screens refresh their selected card. */
	data class RefreshCurrentItem(val itemId: UUID) : CustomMessage
	data object ActionComplete : CustomMessage
}
