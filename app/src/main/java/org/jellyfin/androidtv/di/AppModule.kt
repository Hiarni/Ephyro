package org.jellyfin.androidtv.di

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.NetworkFetcher
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.serviceLoaderEnabled
import coil3.svg.SvgDecoder
import coil3.util.Logger
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.Ephyro
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.auth.repository.UserRepositoryImpl
import org.jellyfin.androidtv.auth.repository.listOwner
import org.jellyfin.androidtv.data.eventhandling.SocketHandler
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ApiPlaylistRepository
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.CustomMessageRepositoryImpl
import org.jellyfin.androidtv.data.repository.ExternalAppRepository
import org.jellyfin.androidtv.data.repository.ItemAhead
import org.jellyfin.androidtv.data.repository.ItemListStore
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.data.repository.ItemMutationRepositoryImpl
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepositoryImpl
import org.jellyfin.androidtv.data.repository.PlaylistRepository
import org.jellyfin.androidtv.data.repository.UserConfigurationRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepositoryImpl
import org.jellyfin.androidtv.data.repository.apiUserViewsLoader
import org.jellyfin.androidtv.data.repository.latestWatched
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.integration.dream.DreamViewModel
import org.jellyfin.androidtv.preference.LiveTvPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.favorites.FavoritesViewModel
import org.jellyfin.androidtv.ui.favorites.MarkedList
import org.jellyfin.androidtv.ui.favorites.apiFavoritesLoader
import org.jellyfin.androidtv.ui.itemhandling.ItemActionHandler
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncherHelper
import org.jellyfin.androidtv.ui.livetv.ApiLiveTvServer
import org.jellyfin.androidtv.ui.livetv.ChannelSorting
import org.jellyfin.androidtv.ui.livetv.GuideFilters
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.livetv.LiveTvServer
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.NavigationRepositoryImpl
import org.jellyfin.androidtv.ui.navigation.StartView
import org.jellyfin.androidtv.ui.playback.OpenVideoPlayers
import org.jellyfin.androidtv.ui.playback.VideoParts
import org.jellyfin.androidtv.ui.playback.external.DefaultExternalPlayerApi
import org.jellyfin.androidtv.ui.playback.external.ExternalPlayerApi
import org.jellyfin.androidtv.ui.playback.external.MpvExternalPlayerApi
import org.jellyfin.androidtv.ui.playback.external.MxExternalPlayerApi
import org.jellyfin.androidtv.ui.playback.external.VimuExternalPlayerApi
import org.jellyfin.androidtv.ui.playback.external.VlcExternalPlayerApi
import org.jellyfin.androidtv.ui.playback.nextup.NextFilmPartFinder
import org.jellyfin.androidtv.ui.playback.nextup.NextFilmPartViewModel
import org.jellyfin.androidtv.ui.playback.nextup.NextUpViewModel
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepositoryImpl
import org.jellyfin.androidtv.ui.playback.stillwatching.StillWatchingViewModel
import org.jellyfin.androidtv.ui.player.photo.ApiPhotoServer
import org.jellyfin.androidtv.ui.player.photo.PhotoPlayerViewModel
import org.jellyfin.androidtv.ui.player.video.ApiSubtitleServer
import org.jellyfin.androidtv.ui.player.video.SubtitleServer
import org.jellyfin.androidtv.ui.player.video.videoStreamOptions
import org.jellyfin.androidtv.ui.search.SearchHistory
import org.jellyfin.androidtv.ui.search.SearchRepository
import org.jellyfin.androidtv.ui.search.SearchRepositoryImpl
import org.jellyfin.androidtv.ui.search.SearchViewModel
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.settings.screen.library.SettingsLibrariesScreenViewModel
import org.jellyfin.androidtv.ui.startup.StartupViewModel
import org.jellyfin.androidtv.ui.startup.UserLoginViewModel
import org.jellyfin.androidtv.ui.tv.browse.BrowseArguments
import org.jellyfin.androidtv.ui.tv.browse.BrowsePages
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowsSource
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowsViewModel
import org.jellyfin.androidtv.ui.tv.browse.MusicRow
import org.jellyfin.androidtv.ui.tv.browse.apiBrowseRowLoader
import org.jellyfin.androidtv.ui.tv.details.ApiDetailServer
import org.jellyfin.androidtv.ui.tv.details.DETAIL_ROWS
import org.jellyfin.androidtv.ui.tv.details.DetailArguments
import org.jellyfin.androidtv.ui.tv.details.DetailServer
import org.jellyfin.androidtv.ui.tv.details.ItemDetailsViewModel
import org.jellyfin.androidtv.ui.tv.guide.GuideOptions
import org.jellyfin.androidtv.ui.tv.guide.LiveTvGuideViewModel
import org.jellyfin.androidtv.ui.tv.home.HomeRowLooks
import org.jellyfin.androidtv.ui.tv.home.HomeViewModel
import org.jellyfin.androidtv.ui.tv.home.apiHomeRowLoader
import org.jellyfin.androidtv.ui.tv.home.homeRowSettings
import org.jellyfin.androidtv.ui.tv.home.homeServerChanges
import org.jellyfin.androidtv.ui.tv.home.nowPlayingTracks
import org.jellyfin.androidtv.ui.tv.library.DataRefreshLibrarySignals
import org.jellyfin.androidtv.ui.tv.library.LibraryBrowseViewModel
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryKind
import org.jellyfin.androidtv.ui.tv.library.LibrarySettingsRepositoryAccess
import org.jellyfin.androidtv.ui.tv.library.StoredFirstCards
import org.jellyfin.androidtv.ui.tv.library.aheadMediaDetailsLoader
import org.jellyfin.androidtv.ui.tv.library.apiLibraryItemLoader
import org.jellyfin.androidtv.ui.tv.library.readLibrariesAhead
import org.jellyfin.androidtv.ui.tv.library.apiLibrarySourceFactory
import org.jellyfin.androidtv.ui.tv.music.NowPlayingViewModel
import org.jellyfin.androidtv.ui.tv.music.nowPlayingChanges
import org.jellyfin.androidtv.ui.tv.rows.DataRefreshRowSignals
import org.jellyfin.androidtv.ui.tv.tracks.ApiTrackListServer
import org.jellyfin.androidtv.ui.tv.tracks.TrackListArguments
import org.jellyfin.androidtv.ui.tv.tracks.TrackListViewModel
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.androidtv.util.HardwareBitmapFallback
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.androidtv.util.apiclient.getSeriesOverview
import org.jellyfin.androidtv.util.coil.CoilTimberLogger
import org.jellyfin.androidtv.util.coil.createCoilConnectivityChecker
import org.jellyfin.androidtv.util.coil.imageDiskCache
import org.jellyfin.androidtv.util.coil.imageMemoryCache
import org.jellyfin.androidtv.util.profile.createDeviceProfile
import org.jellyfin.androidtv.util.sdk.SdkPlaybackHelper
import org.jellyfin.androidtv.wake.LocalWakeNetwork
import org.jellyfin.androidtv.wake.ServerWaker
import org.jellyfin.sdk.Jellyfin as JellyfinSdk
import org.jellyfin.sdk.android.androidDevice
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import java.io.File

val defaultDeviceInfo = named("defaultDeviceInfo")

val appModule = module {
	// SDK
	// Own device id: before Android 8 every app sees the same ANDROID_ID, and the server signs out
	// the older session of a device id, so Ephyro and the official app would keep logging each other out
	single(defaultDeviceInfo) { androidDevice(get()).let { it.copy(id = "ephyro-${it.id}") } }
	single { OkHttpFactory() }
	single { HttpClientOptions() }
	single {
		createJellyfin {
			context = androidContext()

			// Add client info
			val clientName = buildString {
				append(Ephyro.CLIENT_NAME)
				if (BuildConfig.DEBUG) append(" (debug)")
			}
			clientInfo = ClientInfo(clientName, BuildConfig.VERSION_NAME)
			deviceInfo = get(defaultDeviceInfo)

			// Change server version
			minimumServerVersion = ServerRepository.minimumServerVersion

			// Use our own shared factory instance
			apiClientFactory = get<OkHttpFactory>()
			socketConnectionFactory = get<OkHttpFactory>()
		}
	}

	single {
		// Create an empty API instance, the actual values are set by the SessionRepository
		get<JellyfinSdk>().createApi(httpClientOptions = get<HttpClientOptions>())
	}

	single { SocketHandler(get(), get(), get(), get(), get(), get(), get(), get(), ProcessLifecycleOwner.get().lifecycle, isSignedIn = { get<SessionRepository>().currentSession.value != null }) }

	// Coil (images)
	single {
		val okHttpFactory = get<OkHttpFactory>()
		val httpClientOptions = get<HttpClientOptions>()

		@OptIn(ExperimentalCoilApi::class)
		OkHttpNetworkFetcherFactory(
			callFactory = { okHttpFactory.createClient(httpClientOptions) },
			connectivityChecker = ::createCoilConnectivityChecker,
		)
	}

	single {
		ImageLoader.Builder(androidContext()).apply {
			serviceLoaderEnabled(false)
			memoryCache { imageMemoryCache(androidContext()) }
			diskCache { imageDiskCache(androidContext()) }
			logger(CoilTimberLogger(if (BuildConfig.DEBUG) Logger.Level.Warn else Logger.Level.Error))

			components {
				add(get<NetworkFetcher.Factory>())
				add(HardwareBitmapFallback())

				if (AndroidVersion.isAtLeastP) add(AnimatedImageDecoder.Factory())
				else add(GifDecoder.Factory())
				add(SvgDecoder.Factory())
			}
		}.build()
	}

	// Non API related
	single { DataRefreshService() }
	single { OpenVideoPlayers() }
	single { VideoParts() }
	single { InteractionTrackerViewModel(get(), get(), get<VideoParts>()::contains) }

	single<UserRepository> { UserRepositoryImpl() }
	// Lists of the home rows and the libraries on disk, for the next start and without the server
	single {
		val sessions = get<SessionRepository>()
		val context = androidContext()
		ItemListStore(
			directory = { File(context.cacheDir, "item-lists") },
			owner = { sessions.currentSession.value?.listOwner },
		)
	}
	// The title of the card with the focus, for its details page
	single {
		val sessions = get<SessionRepository>()
		val loader = apiLibraryItemLoader(get())
		ItemAhead(
			scope = ProcessLifecycleOwner.get().lifecycleScope,
			owner = { sessions.currentSession.value?.listOwner },
			refresh = get(),
			load = loader::load,
		)
	}
	single<UserViewsRepository> {
		UserViewsRepositoryImpl(
			loader = apiUserViewsLoader(get()),
			store = get(),
			owner = get<SessionRepository>().currentSession.map { it?.listOwner },
			currentOwner = { get<SessionRepository>().currentSession.value?.listOwner },
		)
	}
	single<NotificationsRepository> { NotificationsRepositoryImpl(get(), get()) }
	single<ItemMutationRepository> { ItemMutationRepositoryImpl(get(), get()) }
	single { ServerWaker(androidContext().getSharedPreferences(ServerWaker.NAME, Context.MODE_PRIVATE), LocalWakeNetwork(get())) }
	single<PlaylistRepository> { ApiPlaylistRepository(get(), get(), get()) }
	single { UserConfigurationRepository(get(), get(), get()) }
	single<CustomMessageRepository> { CustomMessageRepositoryImpl() }
	single<NavigationRepository> { NavigationRepositoryImpl(Destinations.home) }
	single { StartView(get(), get(), ItemLauncherHelper::getUserViewDestination) }
	single<SearchRepository> { SearchRepositoryImpl(get()) }
	single<MediaSegmentRepository> { MediaSegmentRepositoryImpl(get()) }
	single<ExternalAppRepository> { ExternalAppRepository(get(), getAll(), get<DefaultExternalPlayerApi>()) }

	// External player APIs
	single { VlcExternalPlayerApi() } bind ExternalPlayerApi::class
	single { MxExternalPlayerApi() } bind ExternalPlayerApi::class
	single { MpvExternalPlayerApi() } bind ExternalPlayerApi::class
	single { VimuExternalPlayerApi() } bind ExternalPlayerApi::class
	single { DefaultExternalPlayerApi() }

	viewModel { StartupViewModel(get(), get(), get(), get(), get(), get(), get(), onAccountGone = { LeanbackChannelWorker.update(get()) }) }
	viewModel { UserLoginViewModel(get(), get(), get(), get(defaultDeviceInfo)) }
	viewModel { NextUpViewModel(get(), get(), get()) }
	viewModel { NextFilmPartViewModel(get(), get(), get(), get(), get()) }
	factory { NextFilmPartFinder(get()) }
	viewModel { StillWatchingViewModel(get(), get(), get(), get()) }
	viewModel { PhotoPlayerViewModel(ApiPhotoServer(get()), get()) }
	single {
		SearchHistory(androidContext().getSharedPreferences(SearchHistory.NAME, Context.MODE_PRIVATE)) {
			get<SessionRepository>().currentSession.value?.listOwner
		}
	}
	viewModel { SearchViewModel(get(), apiLibraryItemLoader(get()), get(), get()) }
	viewModel { (list: MarkedList) -> FavoritesViewModel(apiFavoritesLoader(get(), list), apiLibraryItemLoader(get()), list = list) }
	viewModel {
		HomeViewModel(
			settings = homeRowSettings(get(), get(), get()),
			userViews = get(),
			loader = apiHomeRowLoader(get()),
			store = get(),
			signals = DataRefreshRowSignals(get()),
			itemLoader = apiLibraryItemLoader(get()),
			serverChanges = homeServerChanges(get()),
			settingsArrived = get<PreferencesRepository>().sessionStoresArrived,
			nowPlaying = nowPlayingTracks(get()),
			notifications = get<NotificationsRepository>().notifications,
			onLibraries = { libraries ->
				// Opening a library later doesn't wait for its display preferences
				get<PreferencesRepository>().prefetchLibraryPreferences(libraries.mapNotNull { it.displayPreferencesId })
				ProcessLifecycleOwner.get().lifecycleScope.launch { readLibrariesAhead(get(), libraries) }
			},
		)
	}
	viewModel { NowPlayingViewModel(get(), nowPlayingChanges(get()), nowPlayingTracks(get()), apiLibraryItemLoader(get())) }
	viewModel { DreamViewModel(get(), get(), get(), get(), get()) }
	viewModel { SettingsViewModel() }
	viewModel { SettingsLibrariesScreenViewModel(get()) }
	// Shared by the grid's view model and its page, which reads the layout values from it after the settings dialog
	single { LibrarySettingsRepositoryAccess(get()) }
	// Library grid: the folder and the music overview's include type (null for plain item grids)
	viewModel { (folder: BaseItemDto, includeType: String?) ->
		LibraryBrowseViewModel(
			folder = folder,
			kind = LibraryQueryKind.forFolder(folder, includeType),
			sources = apiLibrarySourceFactory(get()),
			settingsAccess = get<LibrarySettingsRepositoryAccess>(),
			refreshSignals = DataRefreshLibrarySignals(get()),
			itemLoader = apiLibraryItemLoader(get()),
			// With everything a details page needs: OK opens it at once
			mediaDetailsLoader = aheadMediaDetailsLoader(get()),
			store = StoredFirstCards(get(), folder.id, LibraryQueryKind.forFolder(folder, includeType)),
		)
	}

	viewModel { (arguments: BrowseArguments) ->
		BrowseRowsViewModel(
			source = BrowsePages.source(
				api = get(),
				page = arguments.page,
				folder = arguments.folder,
				includeType = arguments.includeType,
				manage = Utils.canManageRecordings(get<UserRepository>().currentUser.value),
				letters = arguments.letters,
				musicSizes = arguments.folder?.let { MusicRow.sizes(get<UserPreferences>(), it.id) }.orEmpty(),
				latestCount = arguments.folder?.let { HomeRowLooks.latestCount(get<UserPreferences>(), it.id) }
					?: get<UserPreferences>()[UserPreferences.latestCount],
				latestWatched = get<UserRepository>().currentUser.value.latestWatched,
			),
			loader = apiBrowseRowLoader(get()),
			signals = DataRefreshRowSignals(get()),
			itemLoader = apiLibraryItemLoader(get()),
		)
	}

	viewModel(named(DETAIL_ROWS)) {
		BrowseRowsViewModel(
			source = BrowseRowsSource(initial = null),
			loader = apiBrowseRowLoader(get()),
			signals = DataRefreshRowSignals(get()),
			itemLoader = apiLibraryItemLoader(get()),
		)
	}
	factory<SubtitleServer> { ApiSubtitleServer(get()) }
	factory<DetailServer> {
		ApiDetailServer(
			api = get(),
			mutations = get(),
			liveTv = get(),
			deviceProfile = { createDeviceProfile(androidContext(), get(), get()) },
			playbackOptions = { item -> get<UserPreferences>().videoStreamOptions(item) },
		)
	}
	viewModel { (arguments: DetailArguments) ->
		ItemDetailsViewModel(
			arguments = arguments,
			server = get<DetailServer>(),
			refresh = get(),
			seriesOverview = { timer -> timer.getSeriesOverview(androidContext()) },
			ahead = get(),
		)
	}

	single<LiveTvServer> { ApiLiveTvServer(get()) }
	single { LiveTvRepository(server = get(), systemPreferences = get(), owner = { get<SessionRepository>().currentSession.value?.listOwner }, sorting = { ChannelSorting(get<LiveTvPreferences>()) }) }
	viewModel {
		LiveTvGuideViewModel(
			repository = get(),
			server = get<DetailServer>(),
			refresh = get(),
			options = { GuideOptions(get<LiveTvPreferences>(), GuideFilters(get())) },
		)
	}

	viewModel { (arguments: TrackListArguments) ->
		TrackListViewModel(
			arguments = arguments,
			server = ApiTrackListServer(get(), get()),
			playlists = get(),
			refresh = get(),
			favorites = { library ->
				BaseItemDto(
					id = library,
					type = BaseItemKind.FOLDER,
					mediaType = MediaType.AUDIO,
					name = androidContext().getString(R.string.lbl_favorites),
					overview = androidContext().getString(R.string.desc_automatic_fav_songs),
				)
			},
		)
	}

	single { BackgroundService(get(), get(), get(), get(), get()) }

	single { MarkdownRenderer(get()) }
	single { ItemLauncher(get(), get(), get(), get(), get()) }
	single { ItemActionHandler(get(), get(), get(), get(), get(), get()) }
	single { KeyProcessor(get()) }
	single<PlaybackHelper> { SdkPlaybackHelper(get(), get(), get(), get(), get(), get(), get()) }
}
