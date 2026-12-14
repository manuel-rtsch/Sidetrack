package io.github.manuelrtsch.sidetrack.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import hrln.interactive.sidekit.design.input.T9Mode
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.search

/**
 * Sidetrack's standalone settings, used when no compatible Sidekit host is installed.
 *
 * The theme store uses the same file for the case colour. The input mode lives
 * here because it belongs to Sidetrack's own shell, not to the SDK's theme contract.
 */
internal class SidetrackLocalSettings(context: Context) {
    private val context = context.applicationContext
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var inputMode: T9Mode
        get() = T9Mode.entries.firstOrNull { it.name == prefs.getString(KEY_INPUT_MODE, null) }
            ?: T9Mode.MultiTap
        set(value) {
            prefs.edit { putString(KEY_INPUT_MODE, value.name) }
        }

    /**
     * The song Now Playing screen draws its artwork behind the controls. Off by default, because it
     * changes how one screen reads rather than how the app looks overall.
     */
    var nowPlayingBackdrop: Boolean
        get() = prefs.getBoolean(KEY_NOW_PLAYING_BACKDROP, false)
        set(value) {
            prefs.edit { putBoolean(KEY_NOW_PLAYING_BACKDROP, value) }
        }

    fun observeNowPlayingBackdrop(onChange: () -> Unit): () -> Unit =
        observe(KEY_NOW_PLAYING_BACKDROP, onChange)

    /**
     * Shrinks the media rows by about a fifth so five fit where four used to. Off by default: the
     * four-row layout is the one the app was designed around.
     */
    var compactRows: Boolean
        get() = prefs.getBoolean(KEY_COMPACT_ROWS, false)
        set(value) {
            prefs.edit { putBoolean(KEY_COMPACT_ROWS, value) }
        }

    fun observeCompactRows(onChange: () -> Unit): () -> Unit = observe(KEY_COMPACT_ROWS, onChange)

    /**
     * Lets the action bar shrink for the keypad, and grow back while a label needs two rows. On by
     * default: the bar follows the input that presses it, and the row of body space it gives back
     * is the reason the height is not fixed. Turning it off keeps the finger-sized bar on a keypad.
     */
    var adaptiveActionBar: Boolean
        get() = prefs.getBoolean(KEY_ADAPTIVE_ACTION_BAR, true)
        set(value) {
            prefs.edit { putBoolean(KEY_ADAPTIVE_ACTION_BAR, value) }
        }

    fun observeAdaptiveActionBar(onChange: () -> Unit): () -> Unit =
        observe(KEY_ADAPTIVE_ACTION_BAR, onChange)

    /**
     * Fades the top of a scrolled list into the header. On by default: the shade keeps a list from
     * meeting the title at a hard edge.
     */
    var headerFade: Boolean
        get() = prefs.getBoolean(KEY_HEADER_FADE, true)
        set(value) {
            prefs.edit { putBoolean(KEY_HEADER_FADE, value) }
        }

    fun observeHeaderFade(onChange: () -> Unit): () -> Unit = observe(KEY_HEADER_FADE, onChange)

    /**
     * The server a password sign-in reached last, per service. It is not a secret — just the
     * address — and it is the only part of the credentials that is remembered after sign-out. The
     * username and password are asked for again.
     */
    fun lastServerUrl(service: ServiceId): String? = prefs.getString(serverKey(service), null)
        ?.takeIf { it.isNotBlank() }

    fun rememberServerUrl(service: ServiceId, url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        prefs.edit { putString(serverKey(service), trimmed) }
    }

    private fun serverKey(service: ServiceId): String = "$KEY_LAST_SERVER_URL${service.value}"

    private fun searchScopesKey(service: ServiceId): String = "$KEY_SEARCH_SCOPES${service.value}"

    /**
     * Recent search terms, newest first. Stored as one string because SharedPreferences' string
     * set has no order, and a search history is only useful in the order it was searched.
     */
    var searchHistory: List<String>
        get() = prefs.getString(KEY_SEARCH_HISTORY, null)
            ?.split(SEARCH_HISTORY_SEPARATOR)
            ?.filter { it.isNotBlank() }
            .orEmpty()
        set(value) {
            prefs.edit {
                putString(KEY_SEARCH_HISTORY, value.joinToString(SEARCH_HISTORY_SEPARATOR))
            }
        }

    /**
     * The search categories the user left switched on for [service], or null when they have never
     * chosen. Per service, because a category one service cannot answer is not a choice on it.
     */
    fun searchScopes(service: ServiceId): Set<SearchScope>? {
        val stored = prefs.getString(searchScopesKey(service), null) ?: return null
        return stored.split(SCOPE_SEPARATOR).mapNotNullTo(LinkedHashSet()) { name ->
            SearchScope.entries.firstOrNull { it.name == name }
        }
    }

    fun rememberSearchScopes(service: ServiceId, scopes: Set<SearchScope>) {
        prefs.edit {
            putString(
                searchScopesKey(service),
                SearchScope.entries.filter {
                    it in scopes
                }.joinToString(SCOPE_SEPARATOR) { it.name }
            )
        }
    }

    private fun observe(key: String, onChange: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == null || changed == key) onChange()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /**
     * The welcome screen is shown exactly once per install. The key is absent on a fresh install
     * and on any install upgrading from a release older than 0.3.4, so those users see it on their
     * next launch; installs that already finished it stay on Home.
     */
    fun hasSeenOnboarding(): Boolean = prefs.getBoolean(KEY_ONBOARDING_SEEN, false)

    fun needsOnboarding(): Boolean = !hasSeenOnboarding()

    /**
     * How far through the three-step setup the user got. Persisted so killing the app mid-setup does
     * not send them back to the first page, and cleared when setup is finished or skipped.
     */
    var onboardingStep: Int
        get() = prefs.getInt(KEY_ONBOARDING_STEP, 0).coerceAtLeast(0)
        set(value) {
            prefs.edit { putInt(KEY_ONBOARDING_STEP, value) }
        }

    fun markOnboardingSeen() {
        prefs.edit {
            putBoolean(KEY_ONBOARDING_SEEN, true)
            remove(KEY_ONBOARDING_STEP)
        }
    }

    companion object {
        const val FILE = "sidetrack_settings"
        const val KEYPAD_FILE = "sidetrack_keypad"
        private const val KEY_INPUT_MODE = "input_mode"

        // Spelled for the artwork it paints, and kept from before the setting was named after the
        // screen, so an install that already turned it on still finds its choice.
        private const val KEY_NOW_PLAYING_BACKDROP = "artwork_backdrop"
        private const val KEY_COMPACT_ROWS = "compact_rows"
        private const val KEY_ADAPTIVE_ACTION_BAR = "adaptive_action_bar"
        private const val KEY_HEADER_FADE = "header_fade"
        private const val KEY_ONBOARDING_SEEN = "onboarding_seen"
        private const val KEY_ONBOARDING_STEP = "onboarding_step"
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val KEY_SEARCH_SCOPES = "search_scopes:"
        private const val KEY_LAST_SERVER_URL = "last_server_url:"

        // A query cannot contain a unit separator: the field is single-line and this is not a
        // character the keypad can type.
        private const val SEARCH_HISTORY_SEPARATOR = "\u001F"

        // Scope names are enum identifiers: no comma in them. Kept as a list so the stored value
        // stays readable and one unknown name cannot discard the rest.
        private const val SCOPE_SEPARATOR = ","
    }
}
