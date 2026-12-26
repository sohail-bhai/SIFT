package com.sohail.sift.data.local

import android.content.Context
import androidx.core.content.edit

/**
 * Small synchronous mirror of the "block screenshots / app lock" choice so the window can
 * set FLAG_SECURE in onCreate, before the first frame is drawn. DataStore stays the source of
 * truth; this value is only a fast startup hint.
 */
object PrivacyShieldStore {
    private const val PREFS_NAME = "sift_privacy_shield"
    private const val KEY_SECURE_ENABLED = "secure_enabled"

    fun isSecureEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SECURE_ENABLED, false)

    fun setSecureEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_SECURE_ENABLED, enabled) }
    }
}
