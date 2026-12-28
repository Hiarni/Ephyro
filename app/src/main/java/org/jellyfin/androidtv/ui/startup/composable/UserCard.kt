package org.jellyfin.androidtv.ui.startup.composable

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProfilePicture
import org.jellyfin.androidtv.ui.base.Text

/** How much a [UserCard] grows with the focus. */
const val USER_CARD_ZOOM = 1.1f

/** The picture and below it the name of a user. */
@Composable
fun UserCard(
	name: String,
	image: String?,
	onClick: () -> Unit,
	onLongClick: () -> Unit,
	modifier: Modifier = Modifier,
	/** Asks for a PIN. */
	locked: Boolean = false,
) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val scale by animateFloatAsState(if (focused) USER_CARD_ZOOM else 1f, label = "UserCardFocusScale")
	val colors = JellyfinTheme.colorScheme

	Column(
		modifier = modifier
			.width(110.dp)
			.scale(scale)
			.combinedClickable(
				interactionSource = interactionSource,
				indication = null,
				role = Role.Button,
				onClick = onClick,
				onLongClick = onLongClick,
			)
	) {
		Box {
			ProfilePicture(
				url = image,
				iconPadding = PaddingValues(24.dp),
				modifier = Modifier
					.fillMaxWidth()
					.aspectRatio(1f)
					.clip(CircleShape)
					.border(2.dp, if (focused) colors.buttonFocused else colors.button, CircleShape)
			)
			if (locked) Icon(
				imageVector = ImageVector.vectorResource(R.drawable.ic_lock),
				contentDescription = stringResource(R.string.pin_asked),
				tint = EphyroColors.Text,
				modifier = Modifier
					.align(Alignment.BottomEnd)
					.background(JellyfinTheme.colorScheme.surface, CircleShape)
					.padding(6.dp)
					.size(16.dp),
			)
		}

		Box(
			modifier = Modifier
				.padding(top = 8.dp)
				.fillMaxWidth()
				.basicMarquee(
					iterations = if (focused) Int.MAX_VALUE else 0,
					initialDelayMillis = 0,
				),
			contentAlignment = Alignment.TopCenter,
		) {
			Text(
				text = name,
				fontSize = 14.sp,
				color = if (focused) colors.onBackground else colors.listCaption,
				maxLines = 1,
			)
		}
	}
}
