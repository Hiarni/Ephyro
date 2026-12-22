package org.jellyfin.androidtv.ui.browsing

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

private val common = listOf(
	SortOption(R.string.lbl_premier_date, ItemSortBy.PREMIERE_DATE, SortOrder.DESCENDING),
	SortOption(R.string.lbl_rating, ItemSortBy.OFFICIAL_RATING, SortOrder.ASCENDING),
	SortOption(R.string.lbl_community_rating, ItemSortBy.COMMUNITY_RATING, SortOrder.DESCENDING),
	SortOption(R.string.lbl_critic_rating, ItemSortBy.CRITIC_RATING, SortOrder.DESCENDING),
)
private val byName = SortOption(R.string.lbl_name, ItemSortBy.SORT_NAME, SortOrder.ASCENDING)

class SortOptionTests : FunSpec({
	test("movie libraries can also sort by runtime") {
		SortOption.forCollectionType(CollectionType.MOVIES) shouldBe listOf(byName) +
			SortOption(R.string.lbl_date_added, ItemSortBy.DATE_CREATED, SortOrder.DESCENDING) +
			common +
			SortOption(R.string.lbl_last_played, ItemSortBy.DATE_PLAYED, SortOrder.DESCENDING) +
			SortOption(R.string.lbl_runtime, ItemSortBy.RUNTIME, SortOrder.ASCENDING)
	}

	test("show libraries sort by series dates") {
		SortOption.forCollectionType(CollectionType.TVSHOWS) shouldBe listOf(byName) +
			SortOption(R.string.lbl_date_show_added, ItemSortBy.DATE_CREATED, SortOrder.DESCENDING) +
			common +
			SortOption(R.string.lbl_last_played, ItemSortBy.SERIES_DATE_PLAYED, SortOrder.DESCENDING) +
			SortOption(R.string.lbl_date_episode_added, ItemSortBy.DATE_LAST_CONTENT_ADDED, SortOrder.DESCENDING)
	}

	test("other libraries have no runtime option") {
		val expected = listOf(byName) +
			SortOption(R.string.lbl_date_added, ItemSortBy.DATE_CREATED, SortOrder.DESCENDING) +
			common +
			SortOption(R.string.lbl_last_played, ItemSortBy.DATE_PLAYED, SortOrder.DESCENDING)
		SortOption.forCollectionType(CollectionType.MUSIC) shouldBe expected
		SortOption.forCollectionType(null) shouldBe expected
	}

	test("options with the same values are equal") {
		SortOption.forCollectionType(CollectionType.MOVIES).indexOf(byName) shouldBe 0
	}
})
