package org.jellyfin.androidtv.di

import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.AuthenticationRepositoryImpl
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.ServerRepositoryImpl
import org.jellyfin.androidtv.auth.repository.ServerUserRepository
import org.jellyfin.androidtv.auth.repository.ServerUserRepositoryImpl
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryImpl
import org.jellyfin.androidtv.auth.repository.UserPins
import org.jellyfin.androidtv.auth.repository.listOwner
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.search.SearchHistory
import org.jellyfin.androidtv.wake.ServerWaker
import org.koin.dsl.module

val authModule = module {
	single { AuthenticationStore(get()) }
	single { AuthenticationPreferences(get()) }
	single { UserPins(get()) }

	single<AuthenticationRepository> {
		AuthenticationRepositoryImpl(
			get(), get(), get(), get(), get(), get(defaultDeviceInfo), get(),
			awaitReports = { get<DataRefreshService>().awaitPlaybackReported() },
		).also { it.endRevoked() }
	}
	single<ServerRepository> {
		ServerRepositoryImpl(get(), get(), onRemove = { server -> get<AuthenticationRepository>().logoutAll(server) }, onRemoved = { server ->
			get<SearchHistory>().forget("$server")
			get<ServerWaker>().forget(server)
		})
	}
	single<ServerUserRepository> {
		ServerUserRepositoryImpl(get(), get(), onRemoved = { user ->
			get<SearchHistory>().forget(listOwner(user.serverId, user.id))
		})
	}
	single<SessionRepository> {
		SessionRepositoryImpl(get(), get(), get(), get(), get(defaultDeviceInfo), get(), get(), get(), onSessionChanged = {
			get<LiveTvRepository>().clear()
			get<DataRefreshService>().forgetPlayback()
			// Also holds the languages chosen last
			get<VideoQueueManager>().clearVideoQueue()
		})
	}

	factory {
		val serverRepository = get<ServerRepository>()
		serverRepository.currentServer.value?.serverVersion ?: ServerRepository.minimumServerVersion
	}
}
