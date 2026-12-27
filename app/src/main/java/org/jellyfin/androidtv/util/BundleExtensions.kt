package org.jellyfin.androidtv.util

import android.os.Bundle

fun createBundle(init: (Bundle.() -> Unit)? = null) = Bundle().also { bundle ->
	if (init != null) bundle.init()
}
