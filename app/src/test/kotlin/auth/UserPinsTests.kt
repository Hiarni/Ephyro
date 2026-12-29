package org.jellyfin.androidtv.auth

import android.view.KeyEvent
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.repository.UserPins
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.ui.base.dialog.digitOf
import java.util.UUID

class UserPinsTests : FunSpec({
	val server = UUID.randomUUID()
	val mara = UUID.randomUUID()
	val ben = UUID.randomUUID()
	val users = mutableMapOf(
		mara to AuthenticationStoreUser(name = "Mara", accessToken = "token"),
		ben to AuthenticationStoreUser(name = "Ben", accessToken = "other"),
	)
	val pins = UserPins(mockk<AuthenticationStore> {
		every { getUser(server, any()) } answers { users[secondArg()] }
		every { putUser(server, any(), any()) } answers { users[secondArg()] = thirdArg(); true }
	})

	test("a PIN is kept as a hash of its own and only it matches") {
		pins.isAsked(server, mara) shouldBe false
		pins.matches(server, mara, "") shouldBe false

		pins.set(server, mara, "0471") shouldBe true
		pins.set(server, ben, "0471") shouldBe true
		users[mara]?.pin.orEmpty() shouldNotContain "0471"
		users[mara]?.pin shouldNotBe users[ben]?.pin
		users[mara]?.accessToken shouldBe "token"
		pins.matches(server, mara, "0471") shouldBe true
		pins.matches(server, mara, "0472") shouldBe false
		pins.matches(server, mara, "471") shouldBe false
	}

	test("a PIN that can not be stored does not count until the next start either") {
		val stored = mutableListOf(AuthenticationStoreUser(name = "Mara", accessToken = "token"))
		val full = UserPins(mockk<AuthenticationStore> {
			every { getUser(server, mara) } answers { stored.last() }
			// Like the store: the memory has it, the file does not
			every { putUser(server, mara, any()) } answers { stored += thirdArg<AuthenticationStoreUser>(); false }
		})
		full.set(server, mara, "1234") shouldBe false
		full.isSet(server, mara) shouldBe false
	}

	test("a signed out account asks for its password, not for the PIN") {
		pins.isAsked(server, mara) shouldBe true
		users[mara] = users.getValue(mara).copy(accessToken = null)
		pins.isAsked(server, mara) shouldBe false
		pins.isSet(server, mara) shouldBe true
	}

	test("without a PIN, or without the account, nothing is asked") {
		pins.set(server, ben, null) shouldBe true
		pins.isSet(server, ben) shouldBe false
		pins.matches(server, ben, "0471") shouldBe false
		pins.set(server, UUID.randomUUID(), "1234") shouldBe false
	}

	test("the number keys of the remote and of a keyboard are digits") {
		digitOf(KeyEvent.KEYCODE_0) shouldBe '0'
		digitOf(KeyEvent.KEYCODE_9) shouldBe '9'
		digitOf(KeyEvent.KEYCODE_NUMPAD_7) shouldBe '7'
		digitOf(KeyEvent.KEYCODE_DPAD_CENTER).shouldBeNull()
	}
})
