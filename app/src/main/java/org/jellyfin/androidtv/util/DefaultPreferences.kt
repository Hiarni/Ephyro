package org.jellyfin.androidtv.util

import android.content.Context
import android.content.SharedPreferences

/** The settings file of the app: the name androidx.preference gave it, so settings from earlier versions stay. */
val Context.defaultSharedPreferences: SharedPreferences
	get() = getSharedPreferences("${packageName}_preferences", Context.MODE_PRIVATE)
