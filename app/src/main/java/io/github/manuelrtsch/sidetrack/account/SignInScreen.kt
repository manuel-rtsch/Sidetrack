package io.github.manuelrtsch.sidetrack.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitCard
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.LoadingScreen
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.FormField
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.noticeBar
import io.github.manuelrtsch.sidetrack.data.SignInKind
import io.github.manuelrtsch.sidetrack.settings.DESCRIPTION_MAX_LINES

/**
 * The values a password form shows as placeholders, and submits when the user presses Sign in
 * without typing anything. Used by Navidrome and Jellyfin to offer their public demos. Null
 * leaves the form literal: empty fields stay empty and fail validation as before.
 */
data class PasswordSignInDefaults(val serverUrl: String, val username: String, val password: String)

/**
 * The credentials a password form submits: [defaults] when every field is blank (the placeholders
 * are a fallback, not examples), otherwise exactly what was typed. A partly filled form is never
 * completed from the defaults, so a server address cannot be paired with someone else's account.
 */

internal fun passwordSignInValues(
    serverUrl: String,
    username: String,
    password: String,
    defaults: PasswordSignInDefaults?
): Triple<String, String, String> {
    val untouched = serverUrl.isBlank() && username.isBlank() && password.isBlank()
    if (!untouched || defaults == null) return Triple(serverUrl, username, password)
    return Triple(defaults.serverUrl, defaults.username, defaults.password)
}

@Composable
fun SignInScreen(
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onDismissNotice: () -> Unit,
    /** The service's display name; blank while the picker has not supplied one. */
    serviceName: String = "",
    passwordAuth: Boolean = false,
    defaults: PasswordSignInDefaults? = null,
    /**
     * The server a previous password sign-in used, when this service remembers one. Only the
     * address is kept; the username and password always start blank.
     */
    initialServerUrl: String = "",
    /**
     * The service is the device's own library: signing in is granting the media permission, so
     * the screen has no fields and the primary action asks the platform instead of a server.
     */
    deviceAuth: Boolean = false,
    /**
     * The service needs no account at all: there is nothing to ask for, so the screen only explains
     * what will be used and the primary action starts the session.
     */
    anonymousAuth: Boolean = false,
    /**
     * The service signs in on its own page inside the app: the screen is the page, and the only
     * thing it hands back is the session the page left behind.
     */
    webSignIn: SignInKind.Web? = null,
    onDeviceSignIn: () -> Unit = {},
    onAnonymousSignIn: () -> Unit = {},
    onWebSignIn: (cookie: String, values: Map<String, String>) -> Unit = { _, _ -> },
    onPasswordSignIn: (
        serverUrl: String,
        username: String,
        password: String
    ) -> Unit = { _, _, _ -> },
    /**
     * The provider is still working: the browser is waiting for its redirect, the password call is
     * in flight, or the media permission dialog is up. The action bar stays live because a second
     * press supersedes a stale attempt on purpose; see `AccountController.startSignIn`.
     */
    pending: Boolean = false
) {
    if (webSignIn != null) {
        WebSignInScreen(
            chrome = chrome,
            signIn = webSignIn,
            pending = pending,
            onWebSignIn = onWebSignIn,
            onSkip = onAnonymousSignIn,
            onBack = onBack,
            onDismissNotice = onDismissNotice
        )
        return
    }
    val colors = SidekitTheme.colors
    val focusManager = LocalFocusManager.current
    var serverUrl by remember { mutableStateOf(initialServerUrl) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    // Typing on the keypad with nothing focused starts in the first blank field, so the form is
    // filled in order. Every field is blank before the demo values count, and then the server
    // takes the typing; a user who later clears the username moves the fallback there.
    val keypadTarget = when {
        serverUrl.isBlank() -> 0
        username.isBlank() -> 1
        password.isBlank() -> 2
        else -> -1
    }
    val submit = if (passwordAuth) {
        {
            val (server, user, secret) = passwordSignInValues(
                serverUrl,
                username,
                password,
                defaults
            )
            onPasswordSignIn(server, user, secret)
        }
    } else {
        onSignIn
    }
    val resources = LocalContext.current.resources
    val namedService = serviceName.ifBlank { resources.getString(R.string.service_name_fallback) }
    val primary = when {
        deviceAuth -> onDeviceSignIn
        anonymousAuth -> onAnonymousSignIn
        else -> submit
    }
    val primaryLabel = resources.getString(
        when {
            deviceAuth -> R.string.signin_allow_access
            anonymousAuth -> R.string.onboarding_continue
            else -> R.string.signin_title
        }
    )
    val pendingTitle = when {
        deviceAuth -> resources.getString(R.string.signin_waiting_access)
        anonymousAuth -> resources.getString(R.string.state_starting)
        passwordAuth -> resources.getString(R.string.signin_signing_in)
        else -> resources.getString(R.string.signin_waiting_for, namedService)
    }
    val pendingHint = if (deviceAuth || passwordAuth || anonymousAuth) {
        null
    } else {
        resources.getString(R.string.signin_finish_browser)
    }
    val baseActions = remember(passwordAuth, deviceAuth, anonymousAuth, onBack, primary) {
        listOf(
            // Back, not About: the picker is the step behind this screen, so the left action is the
            // way to a different service and the bar needs no second, overlapping affordance.
            SideAction.back("back", resources.getString(R.string.action_back), onBack),
            SideAction.forward("signIn", primaryLabel, primary)
        )
    }
    val actions =
        noticeBar(
            chrome.notice,
            onDismissNotice,
            baseActions,
            chrome.noticeKind,
            LocalContext.current.resources
        )
    SidekitScaffold(
        title = resources.getString(R.string.signin_title),
        actions = actions
    ) { padding ->
        if (pending) {
            // The form's values live above this branch, so a failed attempt returns to the fields
            // exactly as they were submitted.
            LoadingScreen(
                Modifier.fillMaxSize().padding(padding),
                title = pendingTitle,
                hint = pendingHint
            )
            return@SidekitScaffold
        }
        val listState = rememberLazyListState()
        SidekitList(padding, state = listState) {
            var rowIndex = 0
            fun LazyListScope.row(key: String, content: @Composable (Modifier) -> Unit) {
                val index = rowIndex++
                item(key = key) { content(Modifier.listFade(listState, index)) }
            }

            row("explain") { modifier ->
                SidekitCard(modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SidekitText(
                            when {
                                deviceAuth -> resources.getString(R.string.signin_device_subtitle)

                                anonymousAuth ->
                                    resources.getString(
                                        R.string.signin_anonymous_subtitle,
                                        namedService
                                    )

                                else -> if (serviceName.isBlank()) {
                                    resources.getString(R.string.signin_connect_account_fallback)
                                } else {
                                    resources.getString(
                                        R.string.signin_connect_account,
                                        serviceName
                                    )
                                }
                            },
                            style = SidekitTheme.typography.bodySmall,
                            maxLines = DESCRIPTION_MAX_LINES
                        )
                        // One sentence per case: what the app does with the secret, nothing else.
                        // A demo needs no mention here — its values sit in the placeholders.
                        SidekitText(
                            when {
                                deviceAuth -> resources.getString(R.string.signin_device_privacy)

                                anonymousAuth -> resources.getString(
                                    R.string.signin_anonymous_privacy
                                )

                                passwordAuth -> resources.getString(
                                    R.string.signin_password_privacy
                                )

                                else -> resources.getString(R.string.signin_browser_privacy)
                            },
                            style = SidekitTheme.typography.caption,
                            color = colors.surfaceA6,
                            maxLines = DESCRIPTION_MAX_LINES
                        )
                    }
                }
            }
            if (passwordAuth) {
                row("server") { modifier ->
                    FormField(
                        serverUrl,
                        { serverUrl = it },
                        label = resources.getString(R.string.signin_server),
                        placeholder =
                            defaults?.serverUrl
                                ?: resources.getString(R.string.signin_server_placeholder),
                        modifier = modifier,
                        focusOnKeypad = keypadTarget == 0,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                        maxLength = SERVER_MAX
                    )
                }
                row("username") { modifier ->
                    FormField(
                        username,
                        { username = it },
                        label = resources.getString(R.string.signin_username),
                        placeholder = defaults?.username,
                        modifier = modifier,
                        focusOnKeypad = keypadTarget == 1,
                        contentType = ContentType.Username,
                        imeAction = ImeAction.Next,
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                        maxLength = USERNAME_MAX
                    )
                }
                row("password") { modifier ->
                    FormField(
                        password,
                        { password = it },
                        label = resources.getString(R.string.signin_password),
                        placeholder = defaults?.password,
                        modifier = modifier,
                        focusOnKeypad = keypadTarget == 2,
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        masked = true,
                        contentType = ContentType.Password,
                        imeAction = ImeAction.Done,
                        onDone = submit
                    )
                }
            }
        }
    }
}

/** The caps that keep a pasted blob from filling the field: a URL and a user name have limits. */
internal const val SERVER_MAX = 255
internal const val USERNAME_MAX = 64
