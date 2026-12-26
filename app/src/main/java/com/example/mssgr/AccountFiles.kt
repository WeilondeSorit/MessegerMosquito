package com.example.mssgr

import android.content.Context
import java.util.UUID

/** Older installations have one local archive. Keep it with the original login. */
internal fun accountSuffix(context: Context, login: String): String {
    val prefs = context.getSharedPreferences("local_profiles", Context.MODE_PRIVATE)
    val owner = prefs.getString("owner", null)
    if (owner == null || owner == login) {
        if (owner == null) prefs.edit().putString("owner", login).apply()
        return ""
    }
    return prefs.getString("profile:$login", null) ?: ("_" + UUID.randomUUID()).also {
        prefs.edit().putString("profile:$login", it).apply()
    }
}
