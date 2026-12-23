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
import androidx.compose.runtime.DisposableEffect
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
import kotlinx.coroutines.withTimeoutOrNull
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
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.design.Tokens
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.koin.compose.koinInject
import timber.log.Timber
import java.util.UUID

private const val SCALE_MIN = 50
private const val SCALE_MAX = 200
private const val SCALE_STEP = 5
private const val SCALE_SAVE_DELAY_MS = 400L

// A slider value that is set locally but not yet sent to the server
private class PendingSave(var pending: Boolean = false)

@Composable
fun SettingsLibrariesDisplayImageSizeScreen(itemId: UUID, displayPreferencesId: String) {
	val item = rememberBaseItemDto(itemId)
	val libraryPreferences = rememberLibraryPreferences(displayPreferencesId) ?: return
	val preferencesRepository = koinInject<PreferencesRepository>()
	val userViewsRepository = koinInject<UserViewsRepository>()
	val scope = rememberCoroutineScope()
	var posterSize by rememberLibraryPreference(libraryPreferences, LibraryPreferences.posterSize)
	var scale by remember(libraryPreferences) {
		mutableIntStateOf(libraryPreferences[LibraryPreferences.posterScale].coerceIn(SCALE_MIN, SCALE_MAX))
	}
	var appliedTo by remember { mutableStateOf<Int?>(null) }
	val scaleSave = remember(libraryPreferences) { PendingSave() }

	// The slider moves in small steps: each step is set locally at once (so the other settings pages and the grid
	// show it), the server only gets the value once it rests for a moment
	LaunchedEffect(libraryPreferences, scale) {
		if (!scaleSave.pending) return@LaunchedEffect
		delay(SCALE_SAVE_DELAY_MS)
		scaleSave.pending = false
		preferencesRepository.commitLibraryPreferences(libraryPreferences)
	}

	// Leaving the page or closing the dialog within the delay still saves the last value
	DisposableEffect(libraryPreferences) {
		onDispose {
			if (scaleSave.pending) {
				scaleSave.pending = false
				preferencesRepository.commitLibraryPreferences(libraryPreferences)
			}
		}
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
							val value = it.toInt().coerceIn(SCALE_MIN, SCALE_MAX)
							if (value != scale) {
								scale = value
								libraryPreferences[LibraryPreferences.posterScale] = value
								scaleSave.pending = true
							}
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
						appliedTo = applyToAllLibraries(userViewsRepository, preferencesRepository, posterSize, scale)
					}
				},
				modifier = Modifier.focusKey("poster_scale_apply_all")
			)
		}
	}
}

/**
 * Writes the cover size into every library with a grid and returns how many the server took. Libraries whose settings
 * couldn't be loaded are skipped, so their other settings aren't overwritten with defaults.
 */
private suspend fun applyToAllLibraries(
	userViewsRepository: UserViewsRepository,
	preferencesRepository: PreferencesRepository,
	posterSize: PosterSize,
	scale: Int,
): Int {
	var count = 0
	try {
		// Never waits forever without the server (the list then comes from the last start or not at all)
		val views = withTimeoutOrNull(LIBRARIES_TIMEOUT_MS) { userViewsRepository.views.first() }.orEmpty()
		for (view in views) {
			val id = view.displayPreferencesId ?: continue
			if (!userViewsRepository.allowGridView(view.collectionType)) continue
			val preferences = preferencesRepository.loadLibraryPreferencesOrNull(id) ?: continue
			preferences[LibraryPreferences.posterSize] = posterSize
			preferences[LibraryPreferences.posterScale] = scale
			if (preferencesRepository.saveLibraryPreferences(preferences)) count++
		}
	} catch (err: ApiClientException) {
		Timber.w(err, "Unable to apply the cover size to all libraries")
	}
	return count
}

private const val LIBRARIES_TIMEOUT_MS = 10_000L
