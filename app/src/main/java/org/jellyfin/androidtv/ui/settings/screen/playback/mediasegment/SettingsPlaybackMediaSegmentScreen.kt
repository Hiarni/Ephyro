package org.jellyfin.androidtv.ui.settings.screen.playback.mediasegment

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.koin.compose.koinInject

@Composable
fun SettingsPlaybackMediaSegmentScreen(
	segmentType: MediaSegmentType
) {
	val router = LocalRouter.current
	val mediaSegmentRepository = koinInject<MediaSegmentRepository>()
	val action = mediaSegmentRepository.getDefaultSegmentTypeAction(segmentType)

	SettingsColumn(
		title = stringResource(segmentType.nameRes),
		overline = stringResource(R.string.pref_playback_media_segments),
	) {
		items(MediaSegmentAction.entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				trailingContent = { RadioButton(checked = action == entry) },
				onClick = {
					mediaSegmentRepository.setDefaultSegmentTypeAction(segmentType, entry)
					router.back()
				},
				modifier = Modifier
					.focusKey("media_segment_action_${entry.name}", initialFocus = action == entry)
			)
		}
	}
}
