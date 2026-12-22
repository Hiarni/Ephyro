package org.jellyfin.androidtv.data.model

data class AppNotification(
	val message: String,
	val dismiss: () -> Unit,
	val public: Boolean,
	/** Whether OK on the home screen removes it; the card then says so. */
	val dismissable: Boolean = true,
)
