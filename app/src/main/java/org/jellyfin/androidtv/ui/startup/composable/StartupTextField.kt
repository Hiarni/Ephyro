package org.jellyfin.androidtv.ui.startup.composable

import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text

private val FieldShape = RoundedCornerShape(10.dp)

/** Keyboards of TVs that know this open at the right, beside the fields. */
private val BesideTheField = PlatformImeOptions("horizontalAlignment=right")

/** The focus of a [StartupTextField] and whether one types in it. */
@Stable
class StartupFieldState {
	internal val focusRequester = FocusRequester()

	/** The keyboard belongs to the field until the focus leaves it; a text field without one takes no input from it. */
	internal var typing by mutableStateOf(false)

	fun requestFocus() = focusRequester.requestFocus()

	/** Focuses the field and opens the keyboard. */
	fun type() {
		typing = true
		requestFocus()
	}
}

/**
 * One line to type in with its [label] above. The keyboard opens with OK, not already with the focus: it covers half the screen.
 * A field that is not [enabled] only shows its text.
 */
@Composable
fun StartupTextField(
	state: TextFieldState,
	label: String,
	imeAction: ImeAction,
	onImeAction: () -> Unit,
	modifier: Modifier = Modifier,
	field: StartupFieldState = remember { StartupFieldState() },
	keyboardType: KeyboardType = KeyboardType.Text,
	autofill: ContentType? = null,
	secret: Boolean = false,
	enabled: Boolean = true,
) = Column(modifier) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val keyboard = LocalSoftwareKeyboardController.current
	val colors = JellyfinTheme.colorScheme

	Text(label, fontSize = 14.sp, color = colors.onBackground)

	val inputModifier = Modifier
		.focusRequester(field.focusRequester)
		.onFocusChanged { if (!it.isFocused && focused) field.typing = false }
		.padding(top = 8.dp)
		.fillMaxWidth()
		.semantics { if (autofill != null) contentType = autofill }
		.onPreviewKeyEvent { event ->
			val native = event.nativeKeyEvent
			when (native.keyCode) {
				KeyEvent.KEYCODE_DPAD_CENTER -> {
					if (native.action == KeyEvent.ACTION_UP) {
						// The first time the field opens it by itself, see showKeyboardOnFocus below
						if (field.typing) keyboard?.show() else field.typing = true
					}
					true
				}

				else -> false
			}
		}
	val textStyle = LocalTextStyle.current.copy(
		color = if (enabled) colors.onBackground else colors.listCaption,
		fontSize = 16.sp,
	)
	val options = KeyboardOptions(
		autoCorrectEnabled = false,
		keyboardType = keyboardType,
		imeAction = imeAction,
		platformImeOptions = BesideTheField,
		showKeyboardOnFocus = field.typing,
	)
	val onAction = KeyboardActionHandler { onImeAction() }
	val decorator = TextFieldDecorator { innerTextField ->
		Box(
			modifier = Modifier
				.border(2.dp, if (focused) colors.inputFocused else colors.input, FieldShape)
				.padding(horizontal = 12.dp, vertical = 10.dp)
		) {
			innerTextField()
		}
	}

	if (secret) BasicSecureTextField(
		state = state,
		modifier = inputModifier,
		enabled = enabled,
		textStyle = textStyle,
		keyboardOptions = options,
		onKeyboardAction = onAction,
		interactionSource = interactionSource,
		cursorBrush = SolidColor(colors.inputFocused),
		decorator = decorator,
	) else BasicTextField(
		state = state,
		modifier = inputModifier,
		enabled = enabled,
		textStyle = textStyle,
		keyboardOptions = options,
		onKeyboardAction = onAction,
		lineLimits = TextFieldLineLimits.SingleLine,
		interactionSource = interactionSource,
		cursorBrush = SolidColor(colors.inputFocused),
		decorator = decorator,
	)
}
