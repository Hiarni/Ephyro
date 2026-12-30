@file:UseSerializers(UUIDSerializer::class)

package org.jellyfin.androidtv.auth.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.util.UUID

/** An account was signed out here, the server at [address] does not know yet. */
@Serializable
data class RevokedAccess(
	val address: String,
	val user: UUID,
	@SerialName("access_token") val accessToken: String,
	@SerialName("revoked_at") val revokedAt: Long,
)
