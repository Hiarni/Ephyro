package org.jellyfin.androidtv.auth

import android.content.Context
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.model.RevokedAccess
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import java.util.UUID

class AuthenticationStoreTests : FunSpec({
	val server = UUID.randomUUID()
	val user = UUID.randomUUID()

	test("servers, users and what is still to be ended on a server are there after a restart") {
		val directory = tempdir()
		val context = mockk<Context> { every { filesDir } returns directory }
		val access = RevokedAccess("http://demo.test", user, "geheim", revokedAt = 5)
		// Every write into an empty folder: on Windows AtomicFile can not replace a file
		val file = directory.resolve("authentication_store.json")
		AuthenticationStore(context).apply {
			putServer(server, AuthenticationStoreServer(name = "Demo", address = "http://demo.test")) shouldBe true
			file.delete()
			putUser(server, user, AuthenticationStoreUser(name = "Mara", accessToken = "geheim")) shouldBe true
			file.delete()
			addRevoked(access) shouldBe true
		}
		AuthenticationStore(context).apply {
			getUser(server, user)?.accessToken shouldBe "geheim"
			getRevoked() shouldBe listOf(access)
			file.delete()
			removeServer(server) shouldBe true
		}
		AuthenticationStore(context).apply {
			getServers().size shouldBe 0
			getRevoked() shouldBe listOf(access)
			file.delete()
			removeRevoked(access) shouldBe true
		}
		AuthenticationStore(context).getRevoked() shouldBe emptyList()
	}

	test("a file of version 1.4.0 is read as it was") {
		val directory = tempdir()
		directory.resolve("authentication_store.json").writeText(
			"""{"version":2,"servers":{"$server":{"name":"Demo","address":"http://demo.test","users":{"$user":{"name":"Mara","access_token":"geheim"}}}}}"""
		)
		AuthenticationStore(mockk<Context> { every { filesDir } returns directory }).apply {
			getServer(server)?.address shouldBe "http://demo.test"
			getUser(server, user)?.name shouldBe "Mara"
			getRevoked() shouldBe emptyList()
		}
	}
})
