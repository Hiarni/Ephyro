package org.jellyfin.androidtv.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Base64
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.Ephyro
import org.jellyfin.androidtv.R
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Locale

/** [sha256] is only set when the package carries a valid release signature. */
data class UpdateInfo(
	val version: String,
	val url: String,
	val size: Long,
	val notes: String,
	val sha256: String? = null,
)

sealed interface UpdateState {
	data object Idle : UpdateState
	data object Checking : UpdateState
	data object UpToDate : UpdateState
	data class Available(val info: UpdateInfo) : UpdateState
	data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
	data class Installing(val info: UpdateInfo) : UpdateState
	data class Failed(@StringRes val message: Int, val info: UpdateInfo?) : UpdateState
}

/**
 * Looks for new releases in the Ephyro repository on GitHub and installs them. An update is only
 * offered when its checksum is signed with the release key, which never leaves the developer's PC:
 * a taken-over GitHub account alone can't ship a false update.
 */
object Updater {
	private const val API = "https://api.github.com/repos/${Ephyro.REPOSITORY}/releases/latest"
	private const val PREFS = "ephyro_updates"
	private const val KEY_CHECKED = "checked_at"
	private const val KEY_CHECKED_VERSION = "checked_version"
	private const val KEY_INFO = "info"
	private const val KEY_FAILED = "failed_at"
	private const val KEY_LIMIT = "limit_until"
	private const val KEY_ANNOUNCED = "announced_version"
	private const val ACTION_STATUS = "dev.hiarni.ephyro.UPDATE_STATUS"
	private const val RETRY_MS = 20 * 60 * 1000L
	private const val CHECK_INTERVAL_MS = 3 * 60 * 60 * 1000L
	private const val LIMIT_MS = 60 * 60 * 1000L
	private const val LIMIT_MAX_MS = 6 * 60 * 60 * 1000L
	private const val INSTALL_STALE_MS = 60_000L

	/** Public release key (ECDSA P-256). Never replace it: installed apps would not accept any update after that. */
	const val RELEASE_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEY17IkfehibhVpfmGC4h0kt1b6QXaCzVynZzdr0Ibz7iSvvnkT+8VSGMuR5zUBccxXTsyIMCxtP+lw90BXVDVWg=="

	/** A debug build has another package name, a release APK could never replace it. */
	val supported: Boolean get() = !BuildConfig.DEBUG

	private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
	val state: StateFlow<UpdateState> = _state.asStateFlow()

	val available: UpdateInfo?
		get() = when (val s = _state.value) {
			is UpdateState.Available -> s.info
			is UpdateState.Downloading -> s.info
			is UpdateState.Installing -> s.info
			is UpdateState.Failed -> s.info
			else -> null
		}

	private val busy: Boolean
		get() = _state.value.let { it is UpdateState.Checking || it is UpdateState.Downloading || it is UpdateState.Installing }

	private var installingSince = 0L

	fun currentVersion(context: Context): String = runCatching {
		context.packageManager.getPackageInfo(context.packageName, 0).versionName
	}.getOrNull().orEmpty()

	/** Brings back an update found earlier, so it is offered right away after a restart. */
	fun restore(context: Context) {
		if (!supported || _state.value != UpdateState.Idle) return
		val json = prefs(context).getString(KEY_INFO, null) ?: return
		val info = runCatching {
			val o = JSONObject(json)
			UpdateInfo(o.getString("version"), o.getString("url"), o.getLong("size"), o.optString("notes"), o.optString("sha256").takeIf { it.length == 64 })
		}.getOrNull()?.takeIf { it.sha256 != null } ?: return
		if (isNewer(currentVersion(context), info.version)) _state.value = UpdateState.Available(info)
	}

	fun dueForCheck(context: Context): Boolean {
		if (!supported || busy) return false
		val p = prefs(context)
		val now = System.currentTimeMillis()
		// After a failure (no network) don't ask on every start, after a GitHub limit wait for its end
		if (now - p.getLong(KEY_FAILED, 0L) in 0 until RETRY_MS) return false
		if (limited(p.getLong(KEY_LIMIT, 0L), now)) return false
		if (p.getString(KEY_CHECKED_VERSION, null) != currentVersion(context)) return true
		val age = now - p.getLong(KEY_CHECKED, 0L)
		return age > CHECK_INTERVAL_MS || age < 0
	}

	/** The version to tell the user about once, or null when there is none or it was told already. */
	fun takeAnnouncement(context: Context): String? {
		val info = available ?: return null
		val p = prefs(context)
		if (p.getString(KEY_ANNOUNCED, null) == info.version) return null
		p.edit { putString(KEY_ANNOUNCED, info.version) }
		return info.version
	}

	// Runs to its end even when the screen that started it is closed, the state would hang otherwise
	suspend fun check(context: Context): UpdateInfo? = withContext(NonCancellable) { checkNow(context.applicationContext) }

	suspend fun install(context: Context) = withContext(NonCancellable) { installNow(context.applicationContext) }

	/** No answer comes when the system's install prompt was left (e.g. with Home): offer the update again. */
	fun releaseStale() {
		val s = _state.value
		if (s is UpdateState.Installing && SystemClock.elapsedRealtime() - installingSince > INSTALL_STALE_MS) {
			_state.value = UpdateState.Available(s.info)
		}
	}

	private suspend fun checkNow(context: Context): UpdateInfo? {
		if (!supported) return null
		if (busy) return available
		val previous = available
		// Asking during a GitHub limit only makes it longer, also when started by hand
		if (limited(prefs(context).getLong(KEY_LIMIT, 0L))) {
			_state.value = previous?.let { UpdateState.Available(it) } ?: UpdateState.Failed(R.string.update_error_limit, null)
			return previous
		}
		_state.value = UpdateState.Checking
		val result = withContext(Dispatchers.IO) { runCatching { fetchLatest() } }
		if (result.isFailure) {
			val limit = (result.exceptionOrNull() as? RateLimited)?.until
			prefs(context).edit {
				if (limit != null) putLong(KEY_LIMIT, limit) else putLong(KEY_FAILED, System.currentTimeMillis())
			}
			_state.value = previous?.let { UpdateState.Available(it) }
				?: UpdateState.Failed(if (limit != null) R.string.update_error_limit else R.string.update_error_offline, null)
			return previous
		}

		val newer = result.getOrNull()?.takeIf { isNewer(currentVersion(context), it.version) }
		prefs(context).edit {
			putLong(KEY_CHECKED, System.currentTimeMillis())
			remove(KEY_FAILED)
			remove(KEY_LIMIT)
			putString(KEY_CHECKED_VERSION, currentVersion(context))
			if (newer?.sha256 != null) {
				putString(
					KEY_INFO,
					JSONObject().put("version", newer.version).put("url", newer.url).put("size", newer.size)
						.put("notes", newer.notes).put("sha256", newer.sha256).toString(),
				)
			} else {
				remove(KEY_INFO)
			}
		}

		return when {
			newer == null -> {
				_state.value = UpdateState.UpToDate
				null
			}

			newer.sha256 == null -> {
				_state.value = UpdateState.Failed(R.string.update_error_signature, null)
				null
			}

			else -> {
				_state.value = UpdateState.Available(newer)
				newer
			}
		}
	}

	private suspend fun installNow(context: Context) {
		val info = available ?: return
		if (_state.value is UpdateState.Downloading || _state.value is UpdateState.Installing) return
		_state.value = UpdateState.Downloading(info, 0f)
		val file = withContext(Dispatchers.IO) { runCatching { download(context, info) }.getOrNull() }
		if (file == null) {
			_state.value = UpdateState.Failed(R.string.update_error_download, info)
			return
		}
		if (!withContext(Dispatchers.IO) { verify(context, file, info) }) {
			file.delete()
			_state.value = UpdateState.Failed(R.string.update_error_file, info)
			return
		}
		_state.value = UpdateState.Installing(info)
		installingSince = SystemClock.elapsedRealtime()
		val status = Intent(context, UpdateReceiver::class.java).setAction(ACTION_STATUS)
		val ok = withContext(Dispatchers.IO) {
			runCatching { ApkInstall.commit(context, file, context.packageName, status) }.isSuccess.also { file.delete() }
		}
		if (!ok) _state.value = UpdateState.Failed(R.string.update_error_install, info)
	}

	internal fun onInstallStatus(context: Context, intent: Intent) {
		if (intent.action != ACTION_STATUS) return
		ApkInstall.onStatus(
			context = context,
			intent = intent,
			onFail = { aborted ->
				_state.value = UpdateState.Failed(if (aborted) R.string.update_error_aborted else R.string.update_error_install, available)
			},
		)
	}

	private class RateLimited(val until: Long) : Exception("GitHub limit")

	private fun fetchLatest(): UpdateInfo? {
		val c = ApkInstall.open(API)
		c.setRequestProperty("Accept", "application/vnd.github+json")
		try {
			val code = c.responseCode
			// GitHub allows 60 requests per hour and IPv4 address (shared behind DS-Lite): wait for the end.
			// Without the notes there is no signature, so there is no fallback without the API.
			if (code == 403 || code == 429) throw RateLimited(limitEnd(c))
			check(code == 200) { "HTTP $code" }
			val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
			val assets = root.optJSONArray("assets") ?: return null
			val tag = root.getString("tag_name")
			val name = "${Ephyro.NAME}-$tag.apk"
			val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name") == name } ?: return null
			val sha = apk.optString("digest").removePrefix("sha256:").lowercase().takeIf { it.length == 64 }
			val notes = root.optString("body")
			return UpdateInfo(
				version = tag.removePrefix("v"),
				url = apk.getString("browser_download_url"),
				size = apk.optLong("size"),
				notes = notes,
				sha256 = sha.takeIf { trusted(tag, name, sha, notes) },
			)
		} finally {
			c.disconnect()
		}
	}

	private fun download(context: Context, info: UpdateInfo): File {
		val dir = File(context.cacheDir, "update").apply { mkdirs() }
		dir.listFiles()?.forEach { it.delete() }
		val file = File(dir, "${Ephyro.NAME}-${info.version}.apk")
		ApkInstall.download(info.url, info.size, file) { _state.value = UpdateState.Downloading(info, it) }
		return file
	}

	/** Removes a downloaded package left over from an earlier update. */
	fun cleanup(context: Context) {
		if (_state.value is UpdateState.Downloading || _state.value is UpdateState.Installing) return
		File(context.cacheDir, "update").listFiles()?.forEach { it.delete() }
	}

	private fun verify(context: Context, file: File, info: UpdateInfo): Boolean = runCatching {
		if (info.sha256 == null || sha256(file) != info.sha256) return false
		val pm = context.packageManager
		val archive = pm.getPackageArchiveInfo(file.path, 0) ?: return false
		val installed = pm.getPackageInfo(context.packageName, 0)
		archive.packageName == context.packageName &&
			PackageInfoCompat.getLongVersionCode(archive) > PackageInfoCompat.getLongVersionCode(installed)
	}.getOrDefault(false)

	private fun sha256(file: File): String {
		val md = MessageDigest.getInstance("SHA-256")
		file.inputStream().use { input ->
			val buf = ByteArray(64 * 1024)
			while (true) {
				val n = input.read(buf)
				if (n < 0) break
				md.update(buf, 0, n)
			}
		}
		return md.digest().joinToString("") { "%02x".format(it) }
	}

	/** Only a package of exactly this version with a valid signature over its checksum: an old signature carries no other package. */
	fun trusted(
		tag: String,
		name: String,
		sha: String?,
		notes: String?,
		key: String = RELEASE_KEY,
		b64: (String) -> ByteArray = { Base64.decode(it, Base64.DEFAULT) },
	) = sha != null && tag.isNotEmpty() && name.contains("-$tag", ignoreCase = true) && isSigned(notes, name, sha, key, b64)

	/**
	 * The release notes end with a hidden block, one line per package: "<name> <signature base64>",
	 * signed over "<name>\n<sha256 lower case>" on the developer's PC. The signature is r||s (64 bytes),
	 * Java expects DER.
	 */
	private fun isSigned(notes: String?, name: String, sha: String, key: String, b64: (String) -> ByteArray): Boolean {
		val m = Regex("^${Regex.escape(name)} ([A-Za-z0-9+/]+={0,2})\\s*$", RegexOption.MULTILINE).find(notes ?: return false) ?: return false
		return runCatching {
			val raw = b64(m.groupValues[1])
			if (raw.size != 64) return false
			fun int(b: ByteArray): ByteArray {
				var i = 0
				while (i < b.size - 1 && b[i] == 0.toByte()) i++
				val v = b.copyOfRange(i, b.size)
				return if (v[0] < 0) byteArrayOf(0) + v else v
			}
			val r = int(raw.copyOfRange(0, 32))
			val s = int(raw.copyOfRange(32, 64))
			val seq = byteArrayOf(2, r.size.toByte()) + r + byteArrayOf(2, s.size.toByte()) + s
			Signature.getInstance("SHA256withECDSA").run {
				initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b64(key))))
				update("$name\n${sha.lowercase()}".toByteArray())
				verify(byteArrayOf(0x30, seq.size.toByte()) + seq)
			}
		}.getOrDefault(false)
	}

	/**
	 * The "- " lines of the release notes, German before the last " · ", English after it.
	 */
	fun notesFor(info: UpdateInfo, language: String = Locale.getDefault().language): List<String> = info.notes.lines()
		.map { it.trim() }
		.filter { it.startsWith("- ") }
		.map { line ->
			val text = line.removePrefix("- ")
			val cut = text.lastIndexOf(" · ")
			when {
				cut < 0 -> text
				language == "de" -> text.substring(0, cut)
				else -> text.substring(cut + 3)
			}
		}

	private class Version(val nums: List<Long>, val pre: List<Long>?)

	private val NUMBERS = Regex("^(\\d+(?:\\.\\d+)*)(.*)$")
	private val PRE = Regex("(alpha|beta|rc|pre|dev)", RegexOption.IGNORE_CASE)

	private fun parse(v: String): Version? {
		val m = NUMBERS.find(v.trim().removePrefix("v").removePrefix("V")) ?: return null
		val nums = m.groupValues[1].split('.').map { it.toLongOrNull() ?: return null }
		val rest = m.groupValues[2]
		val pre = if (PRE.containsMatchIn(rest)) Regex("\\d+").findAll(rest).mapNotNull { it.value.toLongOrNull() }.toList() else null
		return Version(nums, pre)
	}

	private fun compare(a: List<Long>, b: List<Long>): Int {
		for (i in 0 until maxOf(a.size, b.size)) {
			val x = a.getOrElse(i) { 0L }
			val y = b.getOrElse(i) { 0L }
			if (x != y) return x.compareTo(y)
		}
		return 0
	}

	/** True when [latest] is a newer version than [installed]; a pre-release is older than its final version. */
	fun isNewer(installed: String, latest: String): Boolean {
		val a = parse(installed) ?: return false
		val b = parse(latest) ?: return false
		val c = compare(b.nums, a.nums)
		if (c != 0) return c > 0
		return when {
			b.pre == null -> a.pre != null
			a.pre == null -> false
			else -> compare(b.pre, a.pre) > 0
		}
	}

	internal fun limited(until: Long, now: Long = System.currentTimeMillis()) = now < until && until - now <= LIMIT_MAX_MS

	// GitHub names the end in Retry-After (seconds) or X-RateLimit-Reset (Unix time); bounded in case the clock is wrong
	private fun limitEnd(c: HttpURLConnection): Long {
		val now = System.currentTimeMillis()
		val until = c.getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.let { now + it * 1000 }
			?: c.getHeaderField("X-RateLimit-Reset")?.trim()?.toLongOrNull()?.let { it * 1000 }
			?: (now + LIMIT_MS)
		return until.coerceIn(now + 60_000L, now + LIMIT_MAX_MS)
	}

	private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Answer of the system's package installer for our own update. */
class UpdateReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) = Updater.onInstallStatus(context, intent)
}
