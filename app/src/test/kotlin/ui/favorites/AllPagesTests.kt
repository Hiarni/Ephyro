package org.jellyfin.androidtv.ui.favorites

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.detailItem
import org.jellyfin.sdk.model.api.BaseItemKind

class AllPagesTests : FunSpec({
	test("a list longer than a page is complete, and an exact page asks once more") {
		listOf(0, 2, 3, 7).forEach { count ->
			val all = List(count) { detailItem(BaseItemKind.MOVIE, "Film $it") }
			val starts = mutableListOf<Int>()
			allPages(size = 3) { start, size -> starts += start; all.drop(start).take(size) } shouldContainExactly all
			starts shouldBe (0..count step 3).toList()
		}
	}
})
