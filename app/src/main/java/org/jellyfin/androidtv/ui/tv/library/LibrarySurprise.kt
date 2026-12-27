package org.jellyfin.androidtv.ui.tv.library

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.composable.RemoteImage
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.koin.compose.koinInject
import java.util.UUID

/** Films one answer of the server brings, so that most of "another one" needs no waiting. */
private const val SURPRISES_PER_REQUEST = 20

/** How often it asks for films not shown yet before it starts over. */
private const val SURPRISE_TRIES = 4

/** Whether [folder] offers "Surprise me": the film libraries. */
fun offersSurprise(folder: BaseItemDto): Boolean = folder.collectionType == CollectionType.MOVIES

/** Random unwatched films of [folder] that fit the filters of [query]. */
fun surpriseRequest(folder: BaseItemDto, query: LibraryQueryState): GetItemsRequest = libraryItemsRequest(folder, query).copy(
	includeItemTypes = setOf(BaseItemKind.MOVIE),
	recursive = true,
	// A server that groups films into their collections would answer with those
	collapseBoxSetItems = false,
	filters = query.itemFilters(LibraryQueryKind.ITEMS).orEmpty() + ItemFilter.IS_UNPLAYED,
	sortBy = setOf(ItemSortBy.RANDOM),
	sortOrder = null,
	limit = SURPRISES_PER_REQUEST,
	fields = setOf(ItemFields.OVERVIEW, ItemFields.GENRES),
	enableTotalRecordCount = false,
)

/**
 * Picks the films of "Surprise me" from what [load] brings. A film comes back only once the library has no other one:
 * while the library is open it keeps in mind what it showed.
 */
class SurprisePicker(private val load: suspend (LibraryQueryState) -> List<BaseItemDto>) {
	private val waiting = ArrayDeque<BaseItemDto>()
	private val shown = mutableSetOf<UUID>()
	private var query: LibraryQueryState? = null
	private var last: UUID? = null

	/** What was loaded may be watched by now: the next film comes from a new answer. */
	fun reset() = waiting.clear()

	/** The next film for [query], null without any. */
	suspend fun next(query: LibraryQueryState): BaseItemDto? {
		if (query != this.query) {
			this.query = query
			waiting.clear()
			shown.clear()
		}
		if (waiting.isEmpty()) {
			var items = load(query)
			// A full answer is a sample only: the films not shown yet may be missing in it by chance
			var tries = 1
			while (tries++ < SURPRISE_TRIES && items.size >= SURPRISES_PER_REQUEST && items.all { it.id in shown }) items = load(query)
			if (items.all { it.id in shown }) shown.clear()
			waiting += items.filter { it.id !in shown && (it.id != last || items.size == 1) }
		}
		return waiting.removeFirstOrNull()?.also {
			shown += it.id
			last = it.id
		}
	}
}

/** The film [item] of "Surprise me": start it, take another one or see its page. */
@Composable
fun SurpriseDialog(item: BaseItemDto, onPlay: () -> Unit, onAnother: () -> Unit, onDetails: () -> Unit, onClose: () -> Unit) =
	DialogBase(visible = true, onDismissRequest = onClose) {
		val api = koinInject<ApiClient>()
		val initial = remember { FocusRequester() }
		val poster = item.itemImages[ImageType.PRIMARY]
		Row(
			horizontalArrangement = Arrangement.spacedBy(24.dp),
			modifier = Modifier
				.width(640.dp)
				.background(JellyfinTheme.colorScheme.surface, DialogShape)
				.padding(24.dp),
		) {
			RemoteImage(
				url = poster?.getUrl(api, fillHeight = POSTER_PX),
				blurHash = poster?.blurHash,
				aspectRatio = poster?.aspectRatio ?: POSTER_RATIO,
				contentScale = ContentScale.Crop,
				modifier = Modifier
					.size(PosterHeight * POSTER_RATIO, PosterHeight)
					.clip(JellyfinTheme.shapes.small)
					.background(EphyroColors.Surface),
			)
			Column(
				verticalArrangement = Arrangement.spacedBy(8.dp),
				modifier = Modifier
					.weight(1f)
					.heightIn(min = PosterHeight),
			) {
				Text(
					text = item.name.orEmpty(),
					fontSize = 24.sp,
					fontWeight = FontWeight.Medium,
					color = EphyroColors.Text,
					maxLines = 2,
					overflow = TextOverflow.Ellipsis,
				)
				// The rating fills the height it gets
				Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.height(InfoHeight)) {
					BaseItemInfoRow(item = item, mediaSource = null, includeRuntime = true)
				}
				item.genres?.takeIf { it.isNotEmpty() }?.let { genres ->
					Text(genres.joinToString(), fontSize = 14.sp, color = EphyroColors.TextFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				Text(
					text = item.overview.orEmpty(),
					fontSize = 15.sp,
					lineHeight = 21.sp,
					color = EphyroColors.TextSecondary,
					maxLines = 4,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f, fill = false),
				)
				Row(
					horizontalArrangement = Arrangement.spacedBy(12.dp),
					verticalAlignment = Alignment.CenterVertically,
					modifier = Modifier
						.padding(top = 8.dp)
						// Up and down stay here, the first focus goes to the button that starts the film
						.focusProperties { onEnter = { runCatching { initial.requestFocus() } } }
						.focusGroup(),
				) {
					Button(onClick = onPlay, modifier = Modifier.focusRequester(initial)) { Text(stringResource(R.string.lbl_play)) }
					Button(onClick = onAnother) { Text(stringResource(R.string.surprise_another)) }
					Button(onClick = onDetails) { Text(stringResource(R.string.lbl_details)) }
				}
			}
		}
	}

private val DialogShape = RoundedCornerShape(16.dp)
private val PosterHeight = 225.dp
private val InfoHeight = 20.dp
private const val POSTER_RATIO = 2f / 3f
private const val POSTER_PX = 675
