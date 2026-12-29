package org.jellyfin.androidtv.auth.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

const val PIN_LENGTH = 4
private const val SALT_BYTES = 16
private const val HASH_BITS = 160
private const val ITERATIONS = 10_000
private const val HEX = 16

/**
 * The PINs of the users of this device. They keep others on the same sofa out of an account, the server knows nothing about them:
 * its password always signs in. Only a salted hash is stored, next to the access of the user, and goes with them.
 */
class UserPins(private val store: AuthenticationStore) {
	/** Whether this device may only sign them in after their PIN. Signed out they need their password anyway. */
	fun isAsked(serverId: UUID, userId: UUID) = store.getUser(serverId, userId).let { it?.accessToken != null && it.pin != null }

	fun isSet(serverId: UUID, userId: UUID) = store.getUser(serverId, userId)?.pin != null

	suspend fun matches(serverId: UUID, userId: UUID, pin: String): Boolean {
		val (salt, hash) = store.getUser(serverId, userId)?.pin?.split(':')?.takeIf { it.size == 2 } ?: return false
		return MessageDigest.isEqual(hash.toByteArray(), hash(pin, salt).toByteArray())
	}

	/** Null: no PIN anymore. False when it could not be stored. */
	suspend fun set(serverId: UUID, userId: UUID, pin: String?): Boolean {
		val stored = pin?.let {
			val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes).hex()
			"$salt:${hash(it, salt)}"
		}
		val user = store.getUser(serverId, userId) ?: return false
		if (store.putUser(serverId, userId, user.copy(pin = stored))) return true
		// Not in the file: until the next start it would count anyway
		store.putUser(serverId, userId, user)
		return false
	}

	/** Slow on purpose, so not on the main thread. */
	private suspend fun hash(pin: String, salt: String) = withContext(Dispatchers.Default) {
		val spec = PBEKeySpec(pin.toCharArray(), salt.toByteArray(), ITERATIONS, HASH_BITS)
		SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded.hex()
	}

	private fun ByteArray.hex() = joinToString("") { (it.toInt() and 0xFF).toString(HEX).padStart(2, '0') }
}
