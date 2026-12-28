package org.jellyfin.androidtv.constant

enum class ChangeTriggerType {
	LibraryUpdated,
	MoviePlayback,
	TvPlayback,
	MusicPlayback,
	FavoriteUpdate,

	/** The server told of a changed played state or favorite, also one made on another device. */
	UserDataUpdate,
}
