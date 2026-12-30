package org.jellyfin.androidtv.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext

/**
 * Keeps short item lists on disk (home rows, the libraries), so the app can show them right away on the next start or
 * without the server. [owner] names the server and user signed in, null while nobody is: lists of one user are never
 * read by another, and without a user nothing is read or kept.
 */
class ItemListStore(
	private val directory: () -> File,
	private val owner: () -> String?,
	private val now: () -> Long = System::currentTimeMillis,
	private val ioContext: CoroutineContext = Dispatchers.IO,
) {
	private val json = Json {
		ignoreUnknownKeys = true
		explicitNulls = false
	}
	private val serializer = ListSerializer(BaseItemDto.serializer())
	private val memory = ConcurrentHashMap<String, List<BaseItemDto>>()
	private val reading = ConcurrentHashMap<String, Mutex>()

	/** The key of the list [name] of the user signed in now; take it before a request, its answer belongs to that user. */
	fun key(name: String): String? {
		val owner = owner() ?: return null
		return MessageDigest.getInstance("SHA-256").digest("$owner|$name".toByteArray())
			.joinToString("") { "%02x".format(it) }
	}

	suspend fun read(key: String): List<BaseItemDto>? {
		memory[key]?.let { return it }
		// Read ahead and asked for at the same moment: the second one waits for the first instead of doing it all again
		return reading.getOrPut(key) { Mutex() }.withLock {
			memory[key] ?: readFile(key)?.also { memory.putIfAbsent(key, it) }
		}
	}

	private suspend fun readFile(key: String): List<BaseItemDto>? = withContext(ioContext) {
		val file = file(key)
		if (!file.exists()) return@withContext null
		runCatching { json.decodeFromString(serializer, file.readText()) }
			.onFailure { Timber.w(it, "Unable to read a stored item list") }
			.getOrNull()
	}

	suspend fun write(key: String, items: List<BaseItemDto>, limit: Int = MAX_ITEMS) {
		val limited = items.take(limit)
		// Still in use: a list that never changes must not look forgotten to [prune]
		if (memory.put(key, limited) == limited && withContext(ioContext) { file(key).setLastModified(now()) }) return

		// To the end also when the screen is left meanwhile: the list in memory already counts as stored
		withContext(NonCancellable + ioContext) {
			runCatching {
				val file = file(key)
				file.parentFile?.mkdirs()
				// Write to a temporary file first, so an interrupted write never leaves a broken list
				val temporary = File(file.path + ".tmp")
				temporary.writeText(json.encodeToString(serializer, limited))
				if (!temporary.renameTo(file)) {
					file.delete()
					temporary.renameTo(file)
				}
			}.onFailure { Timber.w(it, "Unable to store an item list") }
		}
	}

	/** Deletes lists nobody updated for a month: rows no longer shown, libraries and users that are gone. */
	suspend fun prune() = withContext(ioContext) {
		val limit = now() - MAX_AGE_MS
		directory().listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
	}

	private fun file(key: String) = File(directory(), "$key.json")

	companion object {
		const val MAX_ITEMS = 40
		const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
	}
}
