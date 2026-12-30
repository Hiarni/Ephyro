package org.jellyfin.androidtv.ui.search.composable

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.tv.library.LibraryChip

/** What was searched for last, below the empty search field. [focusRequester] is on the newest. */
@Composable
fun RecentSearches(
	searches: List<String>,
	focusRequester: FocusRequester,
	onPick: (String) -> Unit,
	onForget: () -> Unit,
	modifier: Modifier = Modifier,
) = Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = modifier.padding(top = 18.dp)) {
	Text(
		text = stringResource(R.string.search_recent),
		fontSize = 14.sp,
		color = EphyroColors.TextSecondary,
		modifier = Modifier.padding(horizontal = 48.dp),
	)
	Row(
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		modifier = Modifier
			.horizontalScroll(rememberScrollState())
			.padding(horizontal = 48.dp)
			.focusRestorer(focusRequester)
			.focusGroup(),
	) {
		searches.forEachIndexed { index, search ->
			LibraryChip(
				icon = R.drawable.ic_time,
				label = search,
				active = false,
				modifier = if (index == 0) Modifier.focusRequester(focusRequester) else Modifier,
				onClick = { onPick(search) },
			)
		}
		LibraryChip(R.drawable.ic_trash, stringResource(R.string.search_recent_clear), active = false, modifier = Modifier, onClick = onForget)
	}
}
