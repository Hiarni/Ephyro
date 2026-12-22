package org.jellyfin.androidtv.ui.browsing

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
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
import java.util.UUID

private val items = GetItemsRequest(limit = 1)
private val artists = GetArtistsRequest(limit = 2)
private val albumArtists = GetAlbumArtistsRequest(limit = 3)
private val nextUp = GetNextUpRequest(limit = 4)
private val latest = GetLatestMediaRequest(limit = 5)
private val channels = GetLiveTvChannelsRequest(limit = 6)
private val programs = GetRecommendedProgramsRequest(limit = 7)
private val recordings = GetRecordingsRequest(limit = 8)
private val similar = GetSimilarItemsRequest(itemId = UUID.randomUUID(), limit = 9)
private val resume = GetResumeItemsRequest(limit = 10)
private val specials = GetSpecialsRequest(UUID.randomUUID())
private val triggers = arrayOf(ChangeTriggerType.TvPlayback, ChangeTriggerType.MoviePlayback)

/** Every query of the definition in one list, so a test can check that exactly one of them is set. */
private fun BrowseRowDef.queries(): List<Any?> = listOf(
	query, nextUpQuery, similarQuery, latestItemsQuery, tvChannelQuery, programQuery, recordingQuery,
	seriesTimerQuery, artistsQuery, albumArtistsQuery, resumeQuery, specialsQuery,
)

private fun BrowseRowDef.shouldHave(
	queryType: QueryType,
	query: Any,
	chunkSize: Int = 0,
	staticHeight: Boolean = false,
	preferParentThumb: Boolean = false,
	changeTriggers: Array<ChangeTriggerType>? = null,
) {
	headerText shouldBe "Header"
	this.queryType shouldBe queryType
	this.chunkSize shouldBe chunkSize
	isStaticHeight shouldBe staticHeight
	this.preferParentThumb shouldBe preferParentThumb
	if (changeTriggers == null) this.changeTriggers.shouldBeNull()
	else this.changeTriggers shouldBeSameInstanceAs changeTriggers
	queries().filterNotNull().size shouldBe 1
	queries().first { it != null } shouldBeSameInstanceAs query
}

class BrowseRowDefTests : FunSpec({
	test("item rows keep chunk size, flags, triggers and query type") {
		BrowseRowDef("Header", items, 40).shouldHave(QueryType.Items, items, chunkSize = 40)
		BrowseRowDef("Header", items, 40, true, true)
			.shouldHave(QueryType.Items, items, chunkSize = 40, staticHeight = true, preferParentThumb = true)
		BrowseRowDef("Header", items, 60, triggers).shouldHave(QueryType.Items, items, chunkSize = 60, changeTriggers = triggers)
		BrowseRowDef("Header", items, 0, true, false, triggers)
			.shouldHave(QueryType.Items, items, preferParentThumb = true, changeTriggers = triggers)
		BrowseRowDef("Header", items, 60, false, true, triggers, QueryType.AudioPlaylists)
			.shouldHave(QueryType.AudioPlaylists, items, chunkSize = 60, staticHeight = true, changeTriggers = triggers)
	}

	test("artist rows keep chunk size and triggers") {
		BrowseRowDef("Header", artists, 25, triggers).shouldHave(QueryType.Artists, artists, chunkSize = 25, changeTriggers = triggers)
		BrowseRowDef("Header", albumArtists, 25, triggers)
			.shouldHave(QueryType.AlbumArtists, albumArtists, chunkSize = 25, changeTriggers = triggers)
	}

	test("series timer, next up and latest rows have a static height") {
		BrowseRowDef("Header", GetSeriesTimersRequest).shouldHave(QueryType.SeriesTimer, GetSeriesTimersRequest, staticHeight = true)
		BrowseRowDef("Header", nextUp, triggers).shouldHave(QueryType.NextUp, nextUp, staticHeight = true, changeTriggers = triggers)
		BrowseRowDef("Header", latest, triggers).shouldHave(QueryType.LatestItems, latest, staticHeight = true, changeTriggers = triggers)
	}

	test("live tv rows never re-retrieve") {
		BrowseRowDef("Header", channels).shouldHave(QueryType.LiveTvChannel, channels)
		BrowseRowDef("Header", programs).shouldHave(QueryType.LiveTvProgram, programs)
		BrowseRowDef("Header", recordings).shouldHave(QueryType.LiveTvRecording, recordings)
		BrowseRowDef("Header", recordings, 50).shouldHave(QueryType.LiveTvRecording, recordings, chunkSize = 50)
	}

	test("similar, resume and specials rows") {
		BrowseRowDef("Header", similar, QueryType.SimilarMovies).shouldHave(QueryType.SimilarMovies, similar)
		BrowseRowDef("Header", resume, 0, false, true, triggers)
			.shouldHave(QueryType.Resume, resume, staticHeight = true, changeTriggers = triggers)
		BrowseRowDef("Header", specials).shouldHave(QueryType.Specials, specials)
	}

	test("a missing header stays missing") {
		BrowseRowDef(null, items, 40).headerText.shouldBeNull()
	}
})
