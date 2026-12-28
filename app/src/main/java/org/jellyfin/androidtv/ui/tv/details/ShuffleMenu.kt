package org.jellyfin.androidtv.ui.tv.details

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.tv.library.LibraryChoice
import org.jellyfin.androidtv.ui.tv.library.LibraryChoiceMenu
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource

/** Asks what to shuffle: everything or only what was not watched yet. */
@Composable
fun ShuffleMenu(anchor: TvMenuAnchorSource, onPick: (unwatched: Boolean) -> Unit, onClose: () -> Unit) = LibraryChoiceMenu(
	entries = listOf(
		LibraryChoice(stringResource(R.string.shuffle_choice_all), false),
		LibraryChoice(stringResource(R.string.shuffle_choice_unwatched), false),
	),
	anchor = anchor,
	onPick = { index -> onPick(index == 1) },
	onClose = onClose,
)
