package com.nextupkaraoke.tv

import android.content.Context
import android.net.Uri

/**
 * Persists the configured NextUp TV screen URL and validates / normalizes user input.
 */
object TvPrefs {
    private const val PREFS_NAME = "nextup_tv_prefs"
    private const val KEY_TV_URL = "tv_url"
    private const val KEY_VIEWPORT_WIDTH = "viewport_width"

    /** Default CSS width tuned between 1600p and 1920p to match fullscreen desktop TV browsers. */
    const val DEFAULT_VIEWPORT_WIDTH = 1720
    const val VIEWPORT_WIDTH_COMPACT = 1920
    const val VIEWPORT_WIDTH_NORMAL = 1720
    const val VIEWPORT_WIDTH_LARGE = 1440
    val VIEWPORT_WIDTH_PRESETS = listOf(
        VIEWPORT_WIDTH_COMPACT,
        VIEWPORT_WIDTH_NORMAL,
        VIEWPORT_WIDTH_LARGE
    )

    fun getTvUrl(context: Context): String? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TV_URL, null)
            ?.trim()
        return if (raw.isNullOrEmpty()) null else raw
    }

    fun getViewportWidth(context: Context): Int {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_VIEWPORT_WIDTH, DEFAULT_VIEWPORT_WIDTH)
        return if (saved in VIEWPORT_WIDTH_PRESETS) saved else DEFAULT_VIEWPORT_WIDTH
    }

    fun saveViewportWidth(context: Context, widthPx: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_VIEWPORT_WIDTH, widthPx)
            .apply()
    }

    fun nextViewportWidth(current: Int): Int {
        val idx = VIEWPORT_WIDTH_PRESETS.indexOf(current)
        return if (idx == -1) {
            DEFAULT_VIEWPORT_WIDTH
        } else {
            VIEWPORT_WIDTH_PRESETS[(idx + 1) % VIEWPORT_WIDTH_PRESETS.size]
        }
    }

    fun formatViewportLabel(widthPx: Int): String = when (widthPx) {
        VIEWPORT_WIDTH_COMPACT -> "Size: Compact"
        VIEWPORT_WIDTH_LARGE -> "Size: Large"
        else -> "Size: Normal"
    }

    fun getAppVersionLabel(context: Context): String {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "v${info.versionName ?: "1.0.0"}"
        } catch (_: Exception) {
            "v1.0.0"
        }
    }

    fun saveTvUrl(context: Context, url: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TV_URL, url.trim())
            .apply()
    }

    fun clearTvUrl(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_TV_URL)
            .apply()
    }

    /**
     * Normalizes a pasted URL so it is always safe to load in WebView.
     * - Trims whitespace
     * - Prepends https:// when no scheme is provided
     * - Rejects non-http(s) schemes (e.g., javascript:, file:)
     * - If the user accidentally pasted a guest /queue URL without mode=tv,
     *   automatically appends mode=tv so the TV displays the big-screen view.
     */
    fun normalizeAndValidateUrl(input: String): String? {
        var trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed = "https://$trimmed"
        }

        val uri = try {
            Uri.parse(trimmed)
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host ?: return null
        if (host.isBlank()) return null

        // Convenience: if someone pastes a NextUp /queue URL without mode=tv, add it automatically
        val path = uri.path ?: ""
        if (path.endsWith("/queue") &&
            uri.getQueryParameter("host") != null &&
            uri.getQueryParameter("venue") != null &&
            uri.getQueryParameter("mode") == null
        ) {
            return uri.buildUpon()
                .appendQueryParameter("mode", "tv")
                .build()
                .toString()
        }

        return uri.toString()
    }
}
