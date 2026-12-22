package org.jellyfin.androidtv.constant

import java.util.UUID

sealed interface CustomMessage {
	/** The item [itemId] changed on the server (favorite, played): screens refresh the card of that item. */
	data class RefreshCurrentItem(val itemId: UUID) : CustomMessage
	data object ActionComplete : CustomMessage
}
