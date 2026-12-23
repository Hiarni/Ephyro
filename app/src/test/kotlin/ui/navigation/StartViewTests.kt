package org.jellyfin.androidtv.ui.navigation

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.io.IOException
import java.util.UUID

class StartViewTests : FunSpec({
	val movies = BaseItemDto(id = UUID(0, 1), type = BaseItemKind.COLLECTION_FOLDER, mediaType = MediaType.UNKNOWN)
	val library = mockk<Destination.Fragment>()

	fun startView(
		key: String,
		views: Flow<Collection<BaseItemDto>> = flowOf(listOf(movies)),
		open: suspend (BaseItemDto) -> Destination.Fragment = { library },
	) = StartView(
		mockk<UserPreferences> { every { this@mockk[UserPreferences.startView] } returns key },
		mockk<UserViewsRepository> { every { this@mockk.views } returns views },
		open,
	)

	test("home by default") {
		UserPreferences.startView.defaultValue shouldBe StartView.HOME
		runTest { startView(StartView.HOME).destination().shouldBeNull() }
	}

	test("a library") {
		runTest { startView(movies.id.toString()).destination() shouldBe library }
	}

	test("the home screen when the library is gone, does not answer or fails to open") {
		runTest {
			startView(UUID(0, 9).toString()).destination().shouldBeNull()
			startView(movies.id.toString(), emptyFlow()).destination().shouldBeNull()
			startView(movies.id.toString(), flow { kotlinx.coroutines.awaitCancellation() }).destination().shouldBeNull()
			startView(movies.id.toString(), open = { throw IOException() }).destination().shouldBeNull()
		}
	}
})
