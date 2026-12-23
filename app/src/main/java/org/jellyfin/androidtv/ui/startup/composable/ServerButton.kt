package org.jellyfin.androidtv.ui.startup.composable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase

enum class ServerButtonState { DEFAULT, EDIT, CONNECTING, ERROR }

/** A server with its address and version. */
@Composable
fun ServerButton(
	server: Server,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	state: ServerButtonState = ServerButtonState.DEFAULT,
	onLongClick: (() -> Unit)? = null,
) = ButtonBase(
	onClick = onClick,
	onLongClick = onLongClick,
	modifier = modifier.height(51.dp),
) {
	Row(
		horizontalArrangement = Arrangement.spacedBy(12.dp),
		verticalAlignment = Alignment.CenterVertically,
		modifier = Modifier
			.fillMaxSize()
			.padding(horizontal = 20.dp, vertical = 7.dp)
	) {
		val icon = when (state) {
			ServerButtonState.DEFAULT -> R.drawable.ic_house
			ServerButtonState.EDIT -> R.drawable.ic_house_edit
			ServerButtonState.ERROR -> R.drawable.ic_error
			ServerButtonState.CONNECTING -> null
		}
		if (icon == null) CircularProgressIndicator(modifier = Modifier.size(24.dp))
		else Icon(imageVector = ImageVector.vectorResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))

		Column(
			modifier = Modifier
				.weight(1f)
				.fillMaxHeight(),
			verticalArrangement = Arrangement.SpaceBetween,
		) {
			Text(server.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(server.address, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}

		Text(server.version.orEmpty(), fontSize = 12.sp, modifier = Modifier.align(Alignment.Bottom))
	}
}
