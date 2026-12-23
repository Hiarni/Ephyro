package org.jellyfin.androidtv.ui.tv.details

import android.text.format.DateUtils
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.tv.library.LibraryChoice
import org.jellyfin.androidtv.ui.tv.library.LibraryChoiceMenu
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.ZoneId

private val DialogShape = RoundedCornerShape(16.dp)
private val SummaryScrim = Color(0xE6000000)
private val PaddingTextWidth = 140.dp
private const val SECONDS_PER_MINUTE = 60
private const val MINUTES_PER_HOUR = 60

/** Up to this many minutes a padding is told in minutes: 90 minutes are no whole hours. */
private const val MAX_MINUTES = 90

/** Asks before something is done; the focus starts on [dismiss], or with [harmless] on [confirm]. */
@Composable
fun ConfirmDialog(
	title: String,
	message: String,
	confirm: String,
	dismiss: String,
	onConfirm: () -> Unit,
	onClose: () -> Unit,
	harmless: Boolean = false,
) = DialogBase(visible = true, onDismissRequest = onClose) {
	val initial = remember { FocusRequester() }
	Column(
		modifier = Modifier
			.width(460.dp)
			.background(JellyfinTheme.colorScheme.surface, DialogShape)
			.padding(24.dp)
			.startAt(initial),
	) {
		Text(text = title, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = EphyroColors.Text)
		Text(
			text = message,
			fontSize = 15.sp,
			color = EphyroColors.TextSecondary,
			modifier = Modifier.padding(top = 10.dp, bottom = 20.dp),
		)
		Row(
			horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
			modifier = Modifier.fillMaxWidth(),
		) {
			Button(onClick = onClose, modifier = if (harmless) Modifier else Modifier.focusRequester(initial)) { Text(dismiss) }
			Button(
				onClick = {
					// First, so closing cannot count as a no
					onConfirm()
					onClose()
				},
				modifier = if (harmless) Modifier.focusRequester(initial) else Modifier,
			) { Text(confirm) }
		}
	}
}

private fun Modifier.startAt(initial: FocusRequester) =
	focusProperties { onEnter = { runCatching { initial.requestFocus() } } }.focusGroup()

/** The whole text of a summary that does not fit; up and down scroll, OK and Back close. */
@Composable
fun SummaryDialog(text: AnnotatedString, onClose: () -> Unit) =
	DialogBase(visible = true, onDismissRequest = onClose, scrimColor = SummaryScrim) {
		val scroll = rememberScrollState()
		val scope = rememberCoroutineScope()
		val step = with(LocalDensity.current) { 120.dp.toPx() }
		Box(
			modifier = Modifier
				.fillMaxSize()
				.onKeyEvent { event ->
					val native = event.nativeKeyEvent
					val direction = when (native.keyCode) {
						KeyEvent.KEYCODE_DPAD_DOWN -> 1
						KeyEvent.KEYCODE_DPAD_UP -> -1
						else -> return@onKeyEvent false
					}
					if (native.action == KeyEvent.ACTION_DOWN) scope.launch { scroll.animateScrollBy(direction * step) }
					true
				}
				.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)
				.padding(horizontal = 48.dp, vertical = 27.dp),
		) {
			Box(
				modifier = Modifier
					.align(Alignment.Center)
					.size(600.dp, 400.dp)
					.verticalScroll(scroll),
			) {
				Text(text = text, fontSize = 16.sp, lineHeight = 22.sp, color = EphyroColors.Text)
			}
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(8.dp),
				modifier = Modifier.align(Alignment.BottomStart),
			) {
				Icon(
					imageVector = ImageVector.vectorResource(R.drawable.ic_control_select),
					contentDescription = null,
					tint = EphyroColors.Text,
					modifier = Modifier.size(24.dp),
				)
				Text(text = stringResource(R.string.press_to_close), fontSize = 14.sp, color = EphyroColors.Text)
			}
		}
	}

/** The options of a series recording: how much earlier and later, and which broadcasts. */
@Composable
fun RecordingOptionsDialog(
	program: BaseItemDto,
	options: RecordingOptions,
	onSave: (RecordingOptions) -> Unit,
	onClose: () -> Unit,
) {
	var edited by remember(options) { mutableStateOf(options) }
	DialogBase(visible = true, onDismissRequest = onClose) {
		val initial = remember { FocusRequester() }
		Column(
			horizontalAlignment = Alignment.CenterHorizontally,
			modifier = Modifier
				.width(600.dp)
				.background(JellyfinTheme.colorScheme.surface, DialogShape)
				.padding(horizontal = 28.dp, vertical = 22.dp)
				.startAt(initial),
		) {
			Text(
				text = program.name.orEmpty(),
				fontSize = 24.sp,
				color = EphyroColors.Text,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
			BroadcastTime(program)
			Row(horizontalArrangement = Arrangement.spacedBy(28.dp), modifier = Modifier.padding(top = 20.dp)) {
				PaddingChoice(stringResource(R.string.lbl_begin_padding), edited.prePadding) { edited = edited.copy(prePadding = it) }
				PaddingChoice(stringResource(R.string.lbl_end_padding), edited.postPadding) { edited = edited.copy(postPadding = it) }
			}
			Column(modifier = Modifier.padding(top = 18.dp).width(380.dp)) {
				Text(
					text = stringResource(R.string.lbl_repeat_options),
					fontSize = 14.sp,
					color = EphyroColors.TextSecondary,
					modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
				)
				CheckRow(stringResource(R.string.lbl_only_new_episodes), edited.onlyNew) { edited = edited.copy(onlyNew = it) }
				CheckRow(stringResource(R.string.lbl_record_any_time), edited.anyTime) { edited = edited.copy(anyTime = it) }
				CheckRow(stringResource(R.string.lbl_record_any_channel), edited.anyChannel) { edited = edited.copy(anyChannel = it) }
			}
			Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 20.dp)) {
				Button(
					onClick = {
						onClose()
						onSave(edited)
					},
					modifier = Modifier.focusRequester(initial),
				) { Text(stringResource(R.string.lbl_save)) }
				Button(onClick = onClose) { Text(stringResource(R.string.lbl_cancel)) }
			}
		}
	}
}

@Composable
private fun BroadcastTime(program: BaseItemDto) {
	val start = program.startDate ?: return
	val context = LocalContext.current
	val relative = DateUtils.getRelativeTimeSpanString(
		start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
		System.currentTimeMillis(),
		0,
	)
	Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
		program.channelName?.let { channel ->
			Text(text = stringResource(R.string.lbl_on), fontSize = 14.sp, color = EphyroColors.TextSecondary)
			Text(text = channel, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = EphyroColors.Accent)
		}
		Text(
			text = "${TimeUtils.getFriendlyDate(context, start)} · ${context.getTimeFormatter().format(start)} ($relative)",
			fontSize = 14.sp,
			color = EphyroColors.TextSecondary,
		)
	}
}

/** A button with the chosen padding that opens the list of all of them. */
@Composable
private fun PaddingChoice(label: String, seconds: Int, onChoose: (Int) -> Unit) {
	var open by remember { mutableStateOf(false) }
	val place = remember { mutableStateOf<LayoutCoordinates?>(null) }
	val focus = remember { FocusRequester() }
	val chosen = recordingPaddingIndex(seconds)
	val names = RECORDING_PADDINGS.map { paddingName(it) }
	Column(horizontalAlignment = Alignment.CenterHorizontally) {
		Text(text = label, fontSize = 14.sp, color = EphyroColors.TextSecondary, modifier = Modifier.padding(bottom = 6.dp))
		Button(
			onClick = { open = true },
			modifier = Modifier
				.focusRequester(focus)
				.onGloballyPositioned { place.value = it },
		) { Text(names[chosen], textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = PaddingTextWidth)) }
		// Inside the column: beside it the open menu would count as a third column and push the buttons apart
		if (open) LibraryChoiceMenu(
			entries = names.mapIndexed { index, name -> LibraryChoice(name, index == chosen) },
			anchor = remember {
				TvMenuAnchorSource {
					place.value?.takeIf { it.isAttached }?.boundsInWindow()
						?.let { TvMenuAnchor(it.left, it.top, it.right, it.bottom, zoom = 1f) }
				}
			},
			// The value of the server stays as it is when its own entry is picked again
			onPick = { index -> if (index != chosen) onChoose(RECORDING_PADDINGS[index]) },
			onClose = {
				open = false
				runCatching { focus.requestFocus() }
			},
		)
	}
}

@Composable
private fun paddingName(seconds: Int): String {
	val minutes = seconds / SECONDS_PER_MINUTE
	return when {
		minutes == 0 -> stringResource(R.string.lbl_on_schedule)
		minutes <= MAX_MINUTES -> pluralStringResource(R.plurals.minutes, minutes, minutes)
		else -> (minutes / MINUTES_PER_HOUR).let { pluralStringResource(R.plurals.hours, it, it) }
	}
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	Row(
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(12.dp),
		modifier = Modifier
			.fillMaxWidth()
			.clickable(interactionSource, indication = null, role = Role.Checkbox) { onChange(!checked) }
			.semantics { selected = checked }
			.background(if (focused) EphyroColors.SurfaceHigh else Color.Transparent, RoundedCornerShape(8.dp))
			.padding(horizontal = 12.dp, vertical = 9.dp),
	) {
		Checkbox(checked = checked)
		Text(text = label, fontSize = 15.sp, color = EphyroColors.Text)
	}
}
