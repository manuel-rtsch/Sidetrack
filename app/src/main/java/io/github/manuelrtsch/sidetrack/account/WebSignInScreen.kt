package io.github.manuelrtsch.sidetrack.account

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline as ComposeOutline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.noticeBar
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.SignInKind
import org.json.JSONTokener

/**
 * A service that signs in on its own page, inside the app.
 *
 * There is no OAuth redirect to hand to a browser here: the provider names the page to start on and
 * the page whose cookies are the session, and the user completes the service's own login — including
 * whatever second factor it asks for — in a real web view. Nothing is typed into a field Sidetrack
 * owns and nothing is read from the page except the values the provider named.
 *
 * The screen offers the anonymous session beside the page, because a service like this answers
 * search and playback without an account. Skipping is a decision, not a failure: it starts the same
 * session the service gives a visitor, and the account stays something the user can add later.
 */
@Composable
internal fun WebSignInScreen(
    chrome: ChromeUiState,
    signIn: SignInKind.Web,
    pending: Boolean,
    onWebSignIn: (cookie: String, values: Map<String, String>) -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
    onDismissNotice: () -> Unit
) {
    val resources = LocalContext.current.resources
    // A captured session is what turns the bar's second slot into Continue; before that the slot
    // is the way out without an account, so a user who cannot sign in is never stuck here.
    var captured by remember { mutableStateOf<CapturedSession?>(null) }
    var page by remember { mutableStateOf<WebView?>(null) }
    // Leaving without submitting abandons the browser session too: "use without an account" has to
    // mean the Google cookies the page left are not kept for a later attempt.
    val leave = {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
    DisposableEffect(Unit) {
        onDispose {
            page?.destroy()
            page = null
        }
    }
    val baseActions = remember(captured, pending, onBack, onSkip) {
        buildList {
            add(
                SideAction.back(
                    "back",
                    resources.getString(R.string.action_back),
                    onClick = {
                        leave()
                        onBack()
                    }
                )
            )
            val session = captured
            if (session == null) {
                add(
                    SideAction.forward(
                        "skip",
                        resources.getString(R.string.signin_without_account),
                        onClick = {
                            leave()
                            onSkip()
                        }
                    )
                )
            } else {
                add(
                    SideAction.forward(
                        "continue",
                        resources.getString(
                            if (pending) {
                                R.string.signin_signing_in
                            } else {
                                R.string.onboarding_continue
                            }
                        ),
                        { onWebSignIn(session.cookie, session.values) }
                    )
                )
            }
        }
    }
    val actions =
        noticeBar(chrome.notice, onDismissNotice, baseActions, chrome.noticeKind, resources)
    // The page is a box like the rest of the app: it sits in the scaffold's content padding and is
    // cut to the item shape, so a square web page cannot square off the screen.
    val shape = SidekitTheme.shapes.item
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    SidekitScaffold(
        title = resources.getString(R.string.signin_title),
        actions = actions
    ) { padding ->
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(padding),
            factory = { context ->
                signInWebView(context, signIn) { captured = it }
                    .also { page = it }
                    .also { it.clipToShape(shape, density, layoutDirection) }
            }
        )
    }
}

/** One captured session: the cookie header and the values the provider named. */
private data class CapturedSession(val cookie: String, val values: Map<String, String>)

/**
 * Cuts the web view to [shape], the way the compose content around it is cut.
 *
 * A `Modifier.clip` never reaches this view: the page is a real Android view inside the compose
 * tree, drawn by the view system rather than by compose, so the only clip it honours is its own.
 * The outline is built from the same shape the rest of the app uses, so the page keeps following
 * the item corners if they ever change — and a shape that cannot be expressed as an outline leaves
 * the page square rather than crashing it.
 */
private fun WebView.clipToShape(shape: Shape, density: Density, layoutDirection: LayoutDirection) {
    clipToOutline = true
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val size = Size(view.width.toFloat(), view.height.toFloat())
            val drawn = runCatching {
                shape.createOutline(size, layoutDirection, density)
            }.getOrNull()
            if (drawn is ComposeOutline.Rounded) {
                // One radius for every corner: the item shape is a rounded rectangle, and the
                // platform outline can only carry a uniform one.
                val radius = drawn.roundRect.topLeftCornerRadius.x
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
    }
}

/**
 * The web view, configured for exactly one job: load the provider's page, and report the session
 * it leaves once the browsed address is the provider's cookie page.
 *
 * JavaScript is on because the page is the service's own web player and will not render without
 * it, not because Sidetrack injects anything: the only scripts run here are the provider's own
 * value expressions, and only after the page has signed in.
 */
@SuppressLint("SetJavaScriptEnabled")
private fun signInWebView(
    context: Context,
    signIn: SignInKind.Web,
    onCaptured: (CapturedSession) -> Unit
): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.setSupportMultipleWindows(false)
    settings.javaScriptCanOpenWindowsAutomatically = false
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            if (url == null || !isCookiePage(url, signIn.cookieUrl)) return
            captureSession(view, signIn, onCaptured)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            // Anything that is not the web stays out of the app: an intent:// or a store link
            // cannot be rendered here, and letting the platform try would leave the screen.
            !request.url.scheme.orEmpty().startsWith("http")
    }
    loadUrl(signIn.startUrl)
}

/**
 * True when [url] is the provider's cookie page or a page below it. The path does not matter: the
 * session lives in the cookies of the host, and every route under it is the same sign-in.
 */
internal fun isCookiePage(url: String, cookieUrl: String): Boolean {
    val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return false
    val cookieHost = runCatching { java.net.URI(cookieUrl).host }.getOrNull() ?: return false
    return host.equals(cookieHost, ignoreCase = true) ||
        host.endsWith(".$cookieHost", ignoreCase = true)
}

/**
 * Reads the session the page is holding, then reports it.
 *
 * A page that has not finished signing in leaves no `SAPISID` cookie, and that is the signal to
 * wait: the screen stays on the page and the bar keeps offering the way out. The provider's value
 * expressions are evaluated only once the cookies are there, because they read the signed-in page's
 * own configuration.
 */
private fun captureSession(
    view: WebView,
    signIn: SignInKind.Web,
    onCaptured: (CapturedSession) -> Unit
) {
    val cookie = CookieManager.getInstance().getCookie(signIn.cookieUrl).orEmpty()
    if (!hasAuthCookie(cookie)) return
    if (signIn.pageValues.isEmpty()) {
        onCaptured(CapturedSession(cookie, emptyMap()))
        return
    }
    val values = mutableMapOf<String, String>()
    var remaining = signIn.pageValues.size
    signIn.pageValues.forEach { (name, expression) ->
        view.evaluateJavascript(expression) { raw ->
            jsString(raw)?.let { values[name] = it }
            remaining -= 1
            if (remaining <= 0) onCaptured(CapturedSession(cookie, values.toMap()))
        }
    }
}

/**
 * True when the page holds one of the cookies YouTube accepts as an identity. `SAPISID` is the one
 * the web player always sets; the two `__Secure-*PAPISID` names are the same value under the
 * prefixes a signed-in page uses, and the library accepts any of the three.
 */
internal fun hasAuthCookie(cookie: String): Boolean = AUTH_COOKIES.any { cookie.contains("$it=") }

private val AUTH_COOKIES = listOf("SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID")

/**
 * A script result as text, or null when the page did not publish one.
 *
 * `evaluateJavascript` answers with a JSON value, so a string arrives quoted and everything else —
 * `null`, a number, an object — is not a value this reads. The quote check matters: `JSONTokener`
 * happily turns a bare word into a literal string, and a page that never defined the expression
 * would then look as if it had published one.
 */
internal fun jsString(raw: String?): String? {
    val value = raw?.trim().orEmpty()
    if (!value.startsWith("\"")) return null
    return runCatching {
        JSONTokener(value).nextValue() as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }
}
