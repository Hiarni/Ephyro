package org.jellyfin.androidtv.ui.browsing

import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.querying.GetSeriesTimersRequest
import org.jellyfin.androidtv.data.querying.GetSpecialsRequest
import org.jellyfin.sdk.model.api.request.GetAlbumArtistsRequest
import org.jellyfin.sdk.model.api.request.GetArtistsRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetLatestMediaRequest
import org.jellyfin.sdk.model.api.request.GetLiveTvChannelsRequest
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetRecommendedProgramsRequest
import org.jellyfin.sdk.model.api.request.GetRecordingsRequest
import org.jellyfin.sdk.model.api.request.GetResumeItemsRequest
import org.jellyfin.sdk.model.api.request.GetSimilarItemsRequest

/**
 * Definition of a row: one request of the kind named by [queryType] plus how the row loads and shows it.
 *
 * Only the request that matches the constructor is set. [changeTriggers] null means the row never loads again on its
 * own (see ItemRowAdapter.ReRetrieveIfNeeded).
 */
@Suppress("LongParameterList")
class BrowseRowDef private constructor(
	val headerText: String?,
	val queryType: QueryType,
	val chunkSize: Int = 0,
	val isStaticHeight: Boolean = false,
	val preferParentThumb: Boolean = false,
	val changeTriggers: Array<ChangeTriggerType>? = null,
	val query: GetItemsRequest? = null,
	val nextUpQuery: GetNextUpRequest? = null,
	val similarQuery: GetSimilarItemsRequest? = null,
	val latestItemsQuery: GetLatestMediaRequest? = null,
	val tvChannelQuery: GetLiveTvChannelsRequest? = null,
	val programQuery: GetRecommendedProgramsRequest? = null,
	val recordingQuery: GetRecordingsRequest? = null,
	val seriesTimerQuery: GetSeriesTimersRequest? = null,
	val artistsQuery: GetArtistsRequest? = null,
	val albumArtistsQuery: GetAlbumArtistsRequest? = null,
	val resumeQuery: GetResumeItemsRequest? = null,
	val specialsQuery: GetSpecialsRequest? = null,
) {
	constructor(header: String?, query: GetItemsRequest?, chunkSize: Int) :
		this(header, query, chunkSize, false, false)

	constructor(header: String?, query: GetItemsRequest?, chunkSize: Int, preferParentThumb: Boolean, staticHeight: Boolean) : this(
		headerText = header,
		queryType = QueryType.Items,
		chunkSize = chunkSize,
		isStaticHeight = staticHeight,
		preferParentThumb = preferParentThumb,
		query = query,
	)

	constructor(header: String?, query: GetItemsRequest?, chunkSize: Int, changeTriggers: Array<ChangeTriggerType>?) :
		this(header, query, chunkSize, false, false, changeTriggers)

	constructor(
		header: String?,
		query: GetItemsRequest?,
		chunkSize: Int,
		preferParentThumb: Boolean,
		staticHeight: Boolean,
		changeTriggers: Array<ChangeTriggerType>?,
	) : this(header, query, chunkSize, preferParentThumb, staticHeight, changeTriggers, QueryType.Items)

	constructor(
		header: String?,
		query: GetItemsRequest?,
		chunkSize: Int,
		preferParentThumb: Boolean,
		staticHeight: Boolean,
		changeTriggers: Array<ChangeTriggerType>?,
		queryType: QueryType,
	) : this(
		headerText = header,
		queryType = queryType,
		chunkSize = chunkSize,
		isStaticHeight = staticHeight,
		preferParentThumb = preferParentThumb,
		changeTriggers = changeTriggers,
		query = query,
	)

	constructor(header: String?, query: GetArtistsRequest?, chunkSize: Int, changeTriggers: Array<ChangeTriggerType>?) : this(
		headerText = header,
		queryType = QueryType.Artists,
		chunkSize = chunkSize,
		changeTriggers = changeTriggers,
		artistsQuery = query,
	)

	constructor(header: String?, query: GetAlbumArtistsRequest?, chunkSize: Int, changeTriggers: Array<ChangeTriggerType>?) : this(
		headerText = header,
		queryType = QueryType.AlbumArtists,
		chunkSize = chunkSize,
		changeTriggers = changeTriggers,
		albumArtistsQuery = query,
	)

	constructor(header: String?, query: GetSeriesTimersRequest?) : this(
		headerText = header,
		queryType = QueryType.SeriesTimer,
		isStaticHeight = true,
		seriesTimerQuery = query,
	)

	constructor(header: String?, query: GetNextUpRequest?, changeTriggers: Array<ChangeTriggerType>?) : this(
		headerText = header,
		queryType = QueryType.NextUp,
		isStaticHeight = true,
		changeTriggers = changeTriggers,
		nextUpQuery = query,
	)

	constructor(header: String?, query: GetLatestMediaRequest?, changeTriggers: Array<ChangeTriggerType>?) : this(
		headerText = header,
		queryType = QueryType.LatestItems,
		isStaticHeight = true,
		changeTriggers = changeTriggers,
		latestItemsQuery = query,
	)

	constructor(header: String?, query: GetLiveTvChannelsRequest?) : this(
		headerText = header,
		queryType = QueryType.LiveTvChannel,
		tvChannelQuery = query,
	)

	constructor(header: String?, query: GetRecommendedProgramsRequest?) : this(
		headerText = header,
		queryType = QueryType.LiveTvProgram,
		programQuery = query,
	)

	constructor(header: String?, query: GetRecordingsRequest?) : this(header, query, 0)

	constructor(header: String?, query: GetRecordingsRequest?, chunkSize: Int) : this(
		headerText = header,
		queryType = QueryType.LiveTvRecording,
		chunkSize = chunkSize,
		recordingQuery = query,
	)

	constructor(header: String?, query: GetSimilarItemsRequest?, type: QueryType) : this(
		headerText = header,
		queryType = type,
		similarQuery = query,
	)

	constructor(
		header: String?,
		query: GetResumeItemsRequest?,
		chunkSize: Int,
		preferParentThumb: Boolean,
		staticHeight: Boolean,
		changeTriggers: Array<ChangeTriggerType>?,
	) : this(
		headerText = header,
		queryType = QueryType.Resume,
		chunkSize = chunkSize,
		isStaticHeight = staticHeight,
		preferParentThumb = preferParentThumb,
		changeTriggers = changeTriggers,
		resumeQuery = query,
	)

	constructor(header: String?, query: GetSpecialsRequest?) : this(
		headerText = header,
		queryType = QueryType.Specials,
		specialsQuery = query,
	)
}
