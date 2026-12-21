package org.jellyfin.androidtv.ui.settings.screen.library

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.form.RangeControl
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListControl
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.design.Tokens
import org.koin.compose.koinInject
import java.util.UUID

private const val SCALE_MIN = 50
private const val SCALE_MAX = 200
private const val SCALE_STEP = 5

@Composable
fun SettingsLibrariesDisplayImageSizeScreen(itemId: UUID, displayPreferencesId: String) {
	val item = rememberBaseItemDto(itemId)
	val libraryPreferences = rememberLibraryPreferences(displayPreferencesId) ?: return
	val preferencesRepository = koinInject<PreferencesRepository>()
	val userViewsRepository = koinInject<UserViewsRepository>()
	val scope = rememberCoroutineScope()
	var posterSize by rememberPreference(libraryPreferences, LibraryPreferences.posterSize)
	var scale by remember { mutableIntStateOf(libraryPreferences[LibraryPreferences.posterScale].coerceIn(SCALE_MIN, SCALE_MAX)) }
	var appliedTo by remember { mutableStateOf<Int?>(null) }

	// The slider moves in small steps, the server only gets the value once it rests for a moment
	LaunchedEffect(scale) {
		if (libraryPreferences[LibraryPreferences.posterScale] == scale) return@LaunchedEffect
		delay(400)
		libraryPreferences[LibraryPreferences.posterScale] = scale
		libraryPreferences.commit()
	}

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(item?.name.orEmpty().uppercase()) },
				headingContent = { Text(stringResource(R.string.lbl_image_size)) },
			)
		}

		items(PosterSize.entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				trailingContent = { RadioButton(checked = posterSize == entry) },
				onClick = {
					posterSize = entry
					appliedTo = null
				},
				modifier = Modifier
					.focusKey("poster_size_${entry.name}", initialFocus = posterSize == entry)
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_poster_scale_section)) }) }

		item {
			val interactionSource = remember { MutableInteractionSource() }
			ListControl(
				headingContent = { Text(stringResource(R.string.pref_poster_scale)) },
				interactionSource = interactionSource,
				modifier = Modifier.focusKey("poster_scale"),
			) {
				Row(verticalAlignment = Alignment.CenterVertically) {
					RangeControl(
						modifier = Modifier
							.height(4.dp)
							.weight(1f),
						interactionSource = interactionSource,
						min = SCALE_MIN.toFloat(),
						max = SCALE_MAX.toFloat(),
						stepForward = SCALE_STEP.toFloat(),
						value = scale.toFloat(),
						markers = listOf(100f),
						onValueChange = {
							scale = it.toInt().coerceIn(SCALE_MIN, SCALE_MAX)
							appliedTo = null
						},
					)

					Spacer(Modifier.width(Tokens.Space.spaceSm))

					Box(
						modifier = Modifier.sizeIn(minWidth = 48.dp),
						contentAlignment = Alignment.CenterEnd
					) {
						Text("$scale %")
					}
				}
			}
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_grid), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_poster_scale_apply_all)) },
				captionContent = {
					Text(
						appliedTo?.let { pluralStringResource(R.plurals.pref_poster_scale_applied, it, it) }
							?: stringResource(R.string.pref_poster_scale_apply_all_description)
					)
				},
				onClick = {
					scope.launch {
						var count = 0
						val views = userViewsRepository.views.first()
						for (view in views) {
							val id = view.displayPreferencesId ?: continue
							if (!userViewsRepository.allowGridView(view.collectionType)) continue
							val preferences = preferencesRepository.loadLibraryPreferences(id)
							preferences[LibraryPreferences.posterSize] = posterSize
							preferences[LibraryPreferences.posterScale] = scale
							preferences.commit()
							count++
						}
						appliedTo = count
					}
				},
				modifier = Modifier.focusKey("poster_scale_apply_all")
			)
		}
	}
}
