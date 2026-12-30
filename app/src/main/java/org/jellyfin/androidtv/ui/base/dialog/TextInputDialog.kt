package org.jellyfin.androidtv.ui.base.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.startup.composable.StartupFieldState
import org.jellyfin.androidtv.ui.startup.composable.StartupTextField

private val DialogShape = RoundedCornerShape(16.dp)

/** Asks for one line of text. [onText] takes it, or refuses it with false: then the dialog stays. */
@Composable
fun TextInputDialog(
	title: String,
	label: String,
	confirm: String,
	onText: (String) -> Boolean,
	onClose: () -> Unit,
	initial: String = "",
) = DialogBase(visible = true, onDismissRequest = onClose) {
	val text = rememberTextFieldState(initial)
	val field = remember { StartupFieldState() }
	fun take() {
		if (onText(text.text.trim().toString())) onClose() else field.type()
	}

	// The keyboard at once: there is nothing else to do here
	LaunchedEffect(Unit) { field.type() }
	Column(
		modifier = Modifier
			.width(420.dp)
			.background(JellyfinTheme.colorScheme.surface, DialogShape)
			.padding(24.dp)
			.focusGroup(),
	) {
		Text(title, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = EphyroColors.Text)
		StartupTextField(
			state = text,
			label = label,
			imeAction = ImeAction.Done,
			onImeAction = ::take,
			modifier = Modifier.padding(vertical = 16.dp),
			field = field,
		)
		Row(
			horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
			modifier = Modifier.fillMaxWidth(),
		) {
			Button(onClick = onClose) { Text(stringResource(R.string.btn_cancel)) }
			Button(onClick = ::take) { Text(confirm) }
		}
	}
}
