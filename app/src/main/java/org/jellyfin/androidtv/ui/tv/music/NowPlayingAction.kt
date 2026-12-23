package org.jellyfin.androidtv.ui.tv.music

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.jellyfin.androidtv.R

/** The buttons of the page "Now playing", in their order. */
enum class NowPlayingAction(@DrawableRes val icon: Int, @StringRes val text: Int) {
	PREVIOUS(R.drawable.ic_previous, R.string.lbl_prev_item),
	REWIND(R.drawable.ic_rewind, R.string.rewind),

	/** Pause while music plays. */
	PLAY(R.drawable.ic_play, R.string.lbl_play),
	FAST_FORWARD(R.drawable.ic_fast_forward, R.string.fast_forward),
	NEXT(R.drawable.ic_next, R.string.lbl_next_item),
	REPEAT(R.drawable.ic_loop, R.string.lbl_repeat),
	SHUFFLE(R.drawable.ic_shuffle, R.string.lbl_shuffle_queue),
	ALBUM(R.drawable.ic_album, R.string.lbl_open_album),
	ARTIST(R.drawable.ic_user, R.string.lbl_open_artist),
}
