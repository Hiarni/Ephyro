package org.jellyfin.androidtv.ui.base.dialog

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.PIN_LENGTH
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button

private val PinShape = RoundedCornerShape(16.dp)
private val KeyShape = RoundedCornerShape(10.dp)
private val KeyWidth = 68.dp
private val KeyHeight = 42.dp
private val KeyGap = 8.dp
private val DotSize = 13.dp

/** The focus starts in the middle, close to every key. */
private const val START_KEY = 5
private const val COLUMNS = 3

/** The digit of a key of the remote, or null. */
internal fun digitOf(keyCode: Int): Char? = when (keyCode) {
	in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0' + (keyCode - KeyEvent.KEYCODE_0)
	in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> '0' + (keyCode - KeyEvent.KEYCODE_NUMPAD_0)
	else -> null
}

/**
 * Asks for the digits of a PIN, on the pad or with the number keys of the remote. [onPin] tells what is wrong with it, or null; it
 * closes the dialog itself. A new [title] starts over.
 */
@Composable
fun PinDialog(
	title: String,
	onPin: suspend (String) -> String?,
	onClose: () -> Unit,
	/** Shown below the pad: another way in. */
	alternative: String? = null,
	onAlternative: () -> Unit = {},
) = DialogBase(visible = true, onDismissRequest = onClose) {
	val scope = rememberCoroutineScope()
	val start = remember { FocusRequester() }
	val done = remember { FocusRequester() }
	var pin by remember(title) { mutableStateOf("") }
	var message by remember { mutableStateOf<String?>(null) }
	var checking by remember { mutableStateOf(false) }

	fun type(digit: Char) {
		if (checking || pin.length == PIN_LENGTH) return
		message = null
		pin += digit
		// All there: OK is enough now
		if (pin.length == PIN_LENGTH) runCatching { done.requestFocus() }
	}

	fun delete() {
		if (!checking) pin = pin.dropLast(1)
	}

	fun confirm() {
		if (checking || pin.length < PIN_LENGTH) return
		checking = true
		scope.launch {
			try {
				message = onPin(pin)
				pin = ""
				runCatching { start.requestFocus() }
			} finally {
				checking = false
			}
		}
	}

	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		modifier = Modifier
			.background(JellyfinTheme.colorScheme.surface, PinShape)
			.padding(horizontal = 28.dp, vertical = 22.dp)
			.onPreviewKeyEvent { event ->
				val key = event.nativeKeyEvent
				val digit = digitOf(key.keyCode)
				if (digit == null && key.keyCode != KeyEvent.KEYCODE_DEL) return@onPreviewKeyEvent false
				if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) {
					if (digit != null) type(digit) else delete()
				}
				true
			}
			.focusProperties { onEnter = { runCatching { start.requestFocus() } } }
			.focusGroup(),
	) {
		val width = KeyWidth * COLUMNS + KeyGap * (COLUMNS - 1)
		Text(
			text = title,
			fontSize = 18.sp,
			fontWeight = FontWeight.Medium,
			color = EphyroColors.Text,
			textAlign = TextAlign.Center,
			modifier = Modifier.width(width),
		)
		PinDots(pin.length)
		Text(
			text = message.orEmpty(),
			fontSize = 13.sp,
			color = EphyroColors.TextSecondary,
			textAlign = TextAlign.Center,
			modifier = Modifier
				.width(width)
				.padding(bottom = 10.dp),
		)
		// The digits stand as on every remote, in every language
		CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
			Column(verticalArrangement = Arrangement.spacedBy(KeyGap)) {
				for (row in (1..9).chunked(COLUMNS)) KeyRow {
					for (digit in row) DigitKey(digit, ::type, if (digit == START_KEY) Modifier.focusRequester(start) else Modifier)
				}
				KeyRow {
					IconKey(R.drawable.ic_backspace, R.string.pin_delete_digit, ::delete)
					DigitKey(0, ::type)
					IconKey(R.drawable.ic_check, R.string.lbl_ok, ::confirm, Modifier.focusRequester(done))
				}
			}
		}
		if (alternative != null) Button(onClick = onAlternative, modifier = Modifier.padding(top = 14.dp)) { Text(alternative, fontSize = 13.sp) }
	}
}

@Composable
private fun PinDots(filled: Int) = Row(
	horizontalArrangement = Arrangement.spacedBy(16.dp),
	modifier = Modifier.padding(top = 16.dp, bottom = 10.dp),
) {
	repeat(PIN_LENGTH) { index ->
		Box(
			Modifier
				.size(DotSize)
				.then(if (index < filled) Modifier.background(EphyroColors.Text, CircleShape) else Modifier.border(1.5.dp, EphyroColors.TextSecondary, CircleShape))
		)
	}
}

@Composable
private fun KeyRow(content: @Composable () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) { content() }

@Composable
private fun DigitKey(digit: Int, onType: (Char) -> Unit, modifier: Modifier = Modifier) = Button(
	onClick = { onType('0' + digit) },
	shape = KeyShape,
	contentPadding = PaddingValues(0.dp),
	modifier = modifier.size(KeyWidth, KeyHeight),
) { Text(digit.toString(), fontSize = 18.sp) }

@Composable
private fun IconKey(icon: Int, label: Int, onClick: () -> Unit, modifier: Modifier = Modifier) = Button(
	onClick = onClick,
	shape = KeyShape,
	contentPadding = PaddingValues(0.dp),
	modifier = modifier.size(KeyWidth, KeyHeight),
) { Icon(ImageVector.vectorResource(icon), contentDescription = stringResource(label), modifier = Modifier.size(20.dp)) }
