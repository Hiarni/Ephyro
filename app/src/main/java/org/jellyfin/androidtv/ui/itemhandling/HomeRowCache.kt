package org.jellyfin.androidtv.ui.itemhandling

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.java.KoinJavaComponent
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the last result of the home screen rows (continue watching, next up, latest media, libraries)
 * on disk. On the next start the home screen shows them right away, while the server is asked for
 * fresh data in the background; the fresh result then updates the row in place.
 */
object HomeRowCache {
	private const val DIRECTORY = "home-rows"
	private const val MAX_ITEMS = 40

	private val json = Json {
		ignoreUnknownKeys = true
		explicitNulls = false
	}
	private val serializer = ListSerializer(BaseItemDto.serializer())
	private val memory = ConcurrentHashMap<String, List<BaseItemDto>>()

	/** A key for this row and the signed in user, or null when nobody is signed in. */
	fun key(kind: String, query: Any): String? {
		val session = KoinJavaComponent.get<SessionRepository>(SessionRepository::class.java).currentSession.value
			?: return null
		val raw = "${session.serverId}|${session.userId}|$kind|$query"
		return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
			.joinToString("") { "%02x".format(it) }
	}

	suspend fun read(key: String): List<BaseItemDto>? {
		memory[key]?.let { return it }
		return withContext(Dispatchers.IO) {
			val file = file(key)
			if (!file.exists()) return@withContext null
			runCatching { json.decodeFromString(serializer, file.readText()) }
				.onFailure { Timber.w(it, "Unable to read cached home row") }
				.getOrNull()
		}?.also { memory[key] = it }
	}

	suspend fun write(key: String, items: List<BaseItemDto>) {
		val limited = items.take(MAX_ITEMS)
		if (memory[key] == limited) return
		memory[key] = limited

		withContext(Dispatchers.IO) {
			runCatching {
				val file = file(key)
				file.parentFile?.mkdirs()
				// Write to a temporary file first, so an interrupted write never leaves a broken cache
				val temporary = File(file.path + ".tmp")
				temporary.writeText(json.encodeToString(serializer, limited))
				if (!temporary.renameTo(file)) {
					file.delete()
					temporary.renameTo(file)
				}
			}.onFailure { Timber.w(it, "Unable to write cached home row") }
		}
	}

	private fun file(key: String): File {
		val context = KoinJavaComponent.get<Context>(Context::class.java)
		return File(File(context.cacheDir, DIRECTORY), "$key.json")
	}
}

/**
 * Shows the cached items of a row while it is still empty, so the row appears without waiting for
 * the server. The following fresh result replaces them, matched by item id.
 */
internal suspend fun ItemRowAdapter.showCachedItems(
	key: String?,
	transform: (BaseItemDto, Int) -> BaseRowItem?,
) {
	if (key == null || itemsLoaded > 0 || size() > 0) return
	val cached = HomeRowCache.read(key)
	if (cached.isNullOrEmpty()) return

	setItems(cached, transform)
	// The fresh result replaces the cached items instead of being added after them
	itemsLoaded = 0
}
