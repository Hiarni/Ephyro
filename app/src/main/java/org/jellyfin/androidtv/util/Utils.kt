package org.jellyfin.androidtv.util

import android.content.Context
import org.jellyfin.sdk.model.api.UserDto
import kotlin.math.roundToInt

/**
 * A collection of utility methods, all static.
 */
object Utils {
	@JvmStatic
	fun convertDpToPixel(ctx: Context, dp: Int): Int = (dp * ctx.resources.displayMetrics.density).roundToInt()

	@JvmStatic
	fun canManageRecordings(user: UserDto?): Boolean = user?.policy?.enableLiveTvManagement == true
}
