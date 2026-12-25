package io.github.manuelrtsch.sidetrack.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import hrln.interactive.sidekit.design.input.KeypadModule
import hrln.interactive.sidekit.design.input.LocalKeypad
import hrln.interactive.sidekit.sdk.input.SharedPreferencesKeypadPreferences
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.account.AccountScreen
import io.github.manuelrtsch.sidetrack.account.PasswordSignInDefaults
import io.github.manuelrtsch.sidetrack.account.SignInScreen
import io.github.manuelrtsch.sidetrack.account.WebSignInScreen
import io.github.manuelrtsch.sidetrack.app.ABOUT
import io.github.manuelrtsch.sidetrack.app.ACCOUNT
import io.github.manuelrtsch.sidetrack.app.APPEARANCE
import io.github.manuelrtsch.sidetrack.app.APPEARANCE_LAYOUT
import io.github.manuelrtsch.sidetrack.app.APPEARANCE_THEME
import io.github.manuelrtsch.sidetrack.app.AUDIO_QUALITY
import io.github.manuelrtsch.sidetrack.app.CHANGELOG
import io.github.manuelrtsch.sidetrack.app.CHANGELOG_ENTRY
import io.github.manuelrtsch.sidetrack.app.HELP
import io.github.manuelrtsch.sidetrack.app.HOME
import io.github.manuelrtsch.sidetrack.app.KEYBOARD
import io.github.manuelrtsch.sidetrack.app.KEYPAD_GUIDE
import io.github.manuelrtsch.sidetrack.app.KEYPAD_MODULE
import io.github.manuelrtsch.sidetrack.app.LICENCES
import io.github.manuelrtsch.sidetrack.app.LICENCE_TEXT
import io.github.manuelrtsch.sidetrack.app.LINK_ACCOUNT
import io.github.manuelrtsch.sidetrack.app.ONBOARDING
import io.github.manuelrtsch.sidetrack.app.PLAYBACK
import io.github.manuelrtsch.sidetrack.app.ROOT
import io.github.manuelrtsch.sidetrack.app.SERVICE_PICKER
import io.github.manuelrtsch.sidetrack.app.SETTINGS
import io.github.manuelrtsch.sidetrack.app.SIGN_IN
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.changelogArgs
import io.github.manuelrtsch.sidetrack.app.changelogEntryRoute
import io.github.manuelrtsch.sidetrack.app.licenceTextArgs
import io.github.manuelrtsch.sidetrack.app.licenceTextRoute
import io.github.manuelrtsch.sidetrack.app.navigateOnce
import io.github.manuelrtsch.sidetrack.app.popScreen
import io.github.manuelrtsch.sidetrack.app.sidetrackViewModel
import io.github.manuelrtsch.sidetrack.auth.LocalAudioPermission
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.data.AppSessions
import io.github.manuelrtsch.sidetrack.data.KnownServices
import io.github.manuelrtsch.sidetrack.data.SignInKind
import io.github.manuelrtsch.sidetrack.data.linkAccountKind
import io.github.manuelrtsch.sidetrack.keypad.SidetrackKeyboardScreen
import io.github.manuelrtsch.sidetrack.keypad.SidetrackKeypadGuideScreen
import io.github.manuelrtsch.sidetrack.keypad.SidetrackKeypadModuleScreen
import io.github.manuelrtsch.sidetrack.keypad.selectKeypadModule
import io.github.manuelrtsch.sidetrack.onboarding.SidetrackOnboardingScreen
import io.github.manuelrtsch.sidetrack.playback.PlaybackScreen
import kotlinx.coroutines.launch

internal fun NavGraphBuilder.settingsGraph(
    nav: NavHostController,
    hostBacked: Boolean,
    onKeypadBackOverride: ((() -> Boolean)?) -> Unit = {
    }
) {
    composable(SETTINGS) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val account by vm.accountState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val writes by vm.writesState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val appSession = remember(context) { AppSessions.get(context) }
        // The cache row is the only reader of the size, so the directory walk starts when this
        // screen opens instead of during ViewModel creation.
        LaunchedEffect(Unit) { vm.refreshCacheSize() }
        SettingsScreen(
            account,
            chrome,
            serviceName = appSession.serviceName,
            capabilities = vm.capabilities,
            clearingCache = writes.isRunning(TaskKey.Action.Kind.ClearCache),
            onBack = { nav.popScreen(entry) },
            onPlayback = { nav.navigateOnce(PLAYBACK) },
            onClearCache = vm::clearCache,
            onAccount = { nav.navigateOnce(ACCOUNT) },
            onDismissNotice = vm::dismissNotice,
            // A host-backed Sidekit owns the theme and the keypad, so the Keypad row is hidden
            // rather than offering edits the host would ignore. Appearance stays: the host owns
            // the case colour and the header's density inside it, but not Sidetrack's own row
            // density or its Now Playing backdrop, and the screens drop the host-owned rows
            // themselves.
            onAppearance = { nav.navigateOnce(APPEARANCE) },
            onKeyboard = if (hostBacked) null else ({ nav.navigateOnce(KEYBOARD) }),
            // The Help route is the same Welcome body: it keeps its Back action and returns here
            // instead of clearing the onboarding flag on the way out.
            onTutorial = { nav.navigateOnce(HELP) },
            onAbout = { nav.navigateOnce(ABOUT) }
        )
    }
    composable(SERVICE_PICKER) {
        val context = LocalContext.current
        val appSession = remember(context) { AppSessions.get(context) }
        // The picker is the first screen on a fresh install and a pushed screen when it comes
        // from Sign in. Either way it is the same neutral screen: no pre-selection, and the
        // same two bar actions (About, Help) rather than a back button.
        ServicePickerScreen(
            services = KnownServices,
            onAbout = { nav.navigateOnce(ABOUT) },
            onHelp = { nav.navigateOnce(HELP) },
            onSelect = { id ->
                if (!AppSessions.select(context, id)) {
                    false
                } else {
                    // A service that still holds credentials goes straight in; a new one starts
                    // at sign-in, exactly as it would on the next launch.
                    val next = if (appSession.signedIn.value) HOME else SIGN_IN
                    nav.navigate(next) {
                        popUpTo(ROOT) { inclusive = false }
                        launchSingleTop = true
                    }
                    true
                }
            }
        )
    }
    composable(AUDIO_QUALITY) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val account by vm.accountState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        AudioQualityScreen(
            account,
            chrome,
            onBack = { nav.popScreen(entry) },
            backLabel = settingsBackLabel(nav, LocalContext.current.resources),
            onSelect = vm::setAudioQuality,
            onDismissNotice = vm::dismissNotice
        )
    }
    composable(ACCOUNT) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val account by vm.accountState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val appSession = remember(context) { AppSessions.get(context) }
        AccountScreen(
            account,
            chrome,
            serviceName = appSession.serviceName,
            onBack = { nav.popScreen(entry) },
            backLabel = settingsBackLabel(nav, LocalContext.current.resources),
            onSignOut = {
                vm.signOut()
                // Signing out is the only route back to the picker: choosing a service is a
                // provisioning step, not a setting, so it must not happen behind a live app.
                nav.navigate(SERVICE_PICKER) {
                    popUpTo(ROOT) { inclusive = false }
                    launchSingleTop = true
                }
            },
            // A session without the account is still live; this is how it gains one, and the row
            // is absent for every service whose sign-in *is* the account.
            onConnectAccount = if (account.signedIn && account.linkable && !account.linked) {
                { nav.navigate(LINK_ACCOUNT) { launchSingleTop = true } }
            } else {
                null
            },
            onDismissNotice = vm::dismissNotice
        )
    }
    composable(PLAYBACK) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val account by vm.accountState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        PlaybackScreen(
            account,
            chrome,
            capabilities = vm.capabilities,
            onBack = { nav.popScreen(entry) },
            backLabel = settingsBackLabel(nav, LocalContext.current.resources),
            onAudioQuality = { nav.navigateOnce(AUDIO_QUALITY) },
            onAutoplay = vm::toggleAutoplay,
            onNormalization = vm::toggleNormalization,
            onGapless = vm::toggleGapless,
            onDismissNotice = vm::dismissNotice
        )
    }
    composable(APPEARANCE) { entry ->
        SidetrackAppearanceScreen(
            hostBacked = hostBacked,
            backLabel = settingsBackLabel(nav, LocalContext.current.resources),
            onBack = { nav.popScreen(entry) },
            // A host owns the case colour, so the row that leads to the swatches is not composed
            // and there is nothing to open.
            onTheme = if (hostBacked) null else ({ nav.navigateOnce(APPEARANCE_THEME) }),
            onLayout = { nav.navigateOnce(APPEARANCE_LAYOUT) }
        )
    }
    composable(APPEARANCE_LAYOUT) { entry ->
        // Only Appearance opens it, so Back names Appearance whichever page opened Appearance.
        SidetrackLayoutScreen(onBack = { nav.popScreen(entry) })
    }
    composable(APPEARANCE_THEME) { entry ->
        // Only Appearance opens the swatches, so Back names it whichever page opened Appearance.
        SidetrackThemeScreen(onBack = { nav.popScreen(entry) })
    }
    composable(KEYBOARD) { entry ->
        SidetrackKeyboardScreen(
            onBack = { nav.popScreen(entry) },
            backLabel = settingsBackLabel(nav, LocalContext.current.resources),
            keypadAccessAvailable = !hostBacked,
            onOpenModulePicker = { nav.navigateOnce(KEYPAD_MODULE) },
            onOpenGuide = { nav.navigateOnce(KEYPAD_GUIDE) }
        )
    }
    composable(KEYPAD_GUIDE) { entry ->
        SidetrackKeypadGuideScreen(
            onBack = { nav.popScreen(entry) },
            backLabel = keypadGuideBackLabel(nav, LocalContext.current.resources)
        )
    }
    composable(KEYPAD_MODULE) { entry ->
        val context = LocalContext.current
        val keypad = LocalKeypad.current
        val keypadPrefs = remember(context) {
            SharedPreferencesKeypadPreferences(context, SidetrackLocalSettings.KEYPAD_FILE)
        }
        SidetrackKeypadModuleScreen(
            module =
                keypad?.mapper?.customModule ?: keypad?.module ?: keypadPrefs.module()
                    ?: KeypadModule.T9,
            onBack = { nav.popScreen(entry) },
            onSelect = { module -> selectKeypadModule(keypad, keypadPrefs, module) },
            backLabel = keypadModuleBackLabel(nav, LocalContext.current.resources),
            // The picker opens the guide page itself: a listener who has just changed the module
            // reads its keys in one press, without walking back through Settings to find them.
            onGuide = { nav.navigateOnce(KEYPAD_GUIDE) }
        )
    }
    composable(ABOUT) { entry ->
        val resources = LocalContext.current.resources
        val backLabel = when (nav.previousBackStackEntry?.destination?.route) {
            SIGN_IN -> resources.getString(R.string.signin_title)
            ONBOARDING, HELP -> resources.getString(R.string.welcome_title)
            else -> resources.getString(R.string.settings_title)
        }
        SidetrackAboutScreen(
            onBack = { nav.popScreen(entry) },
            backLabel = backLabel,
            onChangelog = { nav.navigateOnce(CHANGELOG) },
            onLicences = { nav.navigateOnce(LICENCES) }
        )
    }
    composable(LICENCES) { entry ->
        // Only About opens it, so Back names About whichever page opened About itself.
        LicencesScreen(
            onBack = { nav.popScreen(entry) },
            onOpen = { software -> nav.navigateOnce(licenceTextRoute(software)) }
        )
    }
    composable(LICENCE_TEXT, arguments = licenceTextArgs) { entry ->
        // The software travels in the route, but the text is the bundled resource every time: a
        // restored stack reads the same licence, and a build without it says so.
        LicenceTextScreen(
            software = entry.arguments?.getString("software").orEmpty(),
            onBack = { nav.popScreen(entry) }
        )
    }
    composable(CHANGELOG) { entry ->
        // The changelog is only reachable from About, so Back always returns there, whichever page
        // opened About itself (a service screen or Welcome keeps that step below).
        ChangelogScreen(
            entries = rememberChangelogEntries(),
            onBack = { nav.popScreen(entry) },
            onOpen = { version -> nav.navigateOnce(changelogEntryRoute(version)) }
        )
    }
    composable(CHANGELOG_ENTRY, arguments = changelogArgs) { entry ->
        val version = entry.arguments?.getString("version").orEmpty()
        // The version travels in the route, but the text is read from the bundled file each time:
        // a restored stack resolves the same release, and a release removed from the file says so
        // instead of showing the wrong one.
        val entries = rememberChangelogEntries()
        ChangelogEntryScreen(
            entry = entries.firstOrNull { it.version == version },
            onBack = { nav.popScreen(entry) }
        )
    }
    composable(ONBOARDING) {
        onboardingPages(
            nav = nav,
            hostBacked = hostBacked,
            onKeypadBackOverride = onKeypadBackOverride,
            onDone = {
                nav.navigate(HOME) {
                    // Replace setup (and anything still below it, such as Sign in), so Back from
                    // Home leaves Sidetrack instead of replaying the pages. The flag is written
                    // by the screen before this runs.
                    popUpTo(ROOT) { inclusive = false }
                    launchSingleTop = true
                }
            }
        )
    }
    composable(HELP) { entry ->
        // The same pages the first run shows, opened before a service is chosen: they teach the
        // keypad, so they are the most useful thing a first-run user can read here.
        onboardingPages(
            nav = nav,
            hostBacked = hostBacked,
            onKeypadBackOverride = onKeypadBackOverride,
            onDone = { nav.popScreen(entry) },
            onBack = { nav.popScreen(entry) }
        )
    }
    composable(LINK_ACCOUNT) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val account by vm.accountState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val session = remember(context) { AppSessions.get(context) }
        val link = session.runtimeOrNull?.linkAccountKind as? SignInKind.Web
        // The session already exists; this page only adds the account to it. Once it lands — or
        // when the service turns out to offer no page after all — there is nothing left to do here.
        LaunchedEffect(account.linked, link) {
            if (account.linked || link == null) nav.popScreen(entry)
        }
        if (link != null) {
            WebSignInScreen(
                chrome = chrome,
                signIn = link,
                pending = account.authPending,
                onWebSignIn = vm::signInWeb,
                // "Without an account" is the state this page was opened from, so it is just Back.
                onSkip = { nav.popScreen(entry) },
                onBack = { nav.popScreen(entry) },
                onDismissNotice = vm::dismissNotice
            )
        }
    }
    composable(SIGN_IN) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val account by vm.accountState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        LaunchedEffect(account.signedIn) {
            if (account.signedIn) {
                val next = if (SidetrackLocalSettings(
                        context
                    ).needsOnboarding()
                ) {
                    ONBOARDING
                } else {
                    HOME
                }
                nav.navigate(next) {
                    popUpTo(ROOT) { inclusive = false }
                    launchSingleTop = true
                }
            }
        }
        val appSession = AppSessions.get(context)
        val localSettings = remember(context) { SidetrackLocalSettings(context) }
        // The provider describes its own sign-in: a password form with optional public demo
        // defaults, or a browser/custom-tab flow with no fields. No shared code names a service.
        val signInKind = appSession.provider?.signInKind
        val passwordAuth = signInKind is SignInKind.Password
        val deviceAuth = signInKind is SignInKind.Device
        val anonymousAuth = signInKind is SignInKind.Anonymous
        // A web sign-in is a page, not a form: the screen below hands it over when it is one.
        val webSignIn = signInKind as? SignInKind.Web
        val defaults = (signInKind as? SignInKind.Password)?.defaults?.let {
            PasswordSignInDefaults(it.serverUrl, it.username, it.password)
        }
        // Only the address survives sign-out; the form asks for the username and password again.
        // A demo address is not prefilled, so the untouched-form fallback still fills all three
        // demo fields instead of leaving the username and password blank beside a real value.
        val serviceId = appSession.provider?.id
        val lastServerUrl = remember(serviceId, passwordAuth, defaults) {
            if (passwordAuth) {
                serviceId?.let(localSettings::lastServerUrl)
                    ?.takeUnless { it == defaults?.serverUrl }
                    .orEmpty()
            } else {
                ""
            }
        }
        // A device library signs in by asking for the media permission. The result is handed to
        // the provider either way: it checks the grant itself and names what is missing.
        val permission =
            rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                vm.signInDevice()
            }
        SignInScreen(
            chrome,
            onBack = {
                if (nav.currentBackStackEntry?.id == entry.id) {
                    // Usually the picker is the step behind. A signed-out launch of a provisioned
                    // install starts here with nothing behind, so Back opens the picker instead of
                    // being a dead end — the same answer, reached without a state to check.
                    if (!nav.popBackStack()) {
                        nav.navigateOnce(SERVICE_PICKER)
                    }
                }
            },
            onSignIn = vm::signIn,
            onDismissNotice = vm::dismissNotice,
            serviceName = appSession.serviceName,
            passwordAuth = passwordAuth,
            defaults = defaults,
            initialServerUrl = lastServerUrl,
            deviceAuth = deviceAuth,
            anonymousAuth = anonymousAuth,
            webSignIn = webSignIn,
            onDeviceSignIn = { permission.launch(LocalAudioPermission) },
            onAnonymousSignIn = vm::signInAnonymous,
            onWebSignIn = vm::signInWeb,
            onPasswordSignIn = vm::signIn,
            pending = account.authPending
        )
    }
}

/**
 * The setup pages, reached two ways: as the first run (which replaces the back stack) and from
 * Help (which goes back). Both need the signed-in state to know whether the quality page is
 * reachable, and both must set the keypad back override, so they share one body.
 */
@Composable
private fun onboardingPages(
    nav: NavHostController,
    hostBacked: Boolean,
    onKeypadBackOverride: ((() -> Boolean)?) -> Unit,
    onDone: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val appSession = remember(context) { AppSessions.get(context) }
    val signedIn by appSession.signedIn.collectAsStateWithLifecycle()
    SidetrackOnboardingScreen(
        hostBacked = hostBacked,
        onAbout = { nav.navigateOnce(ABOUT) },
        onKeyboard = { nav.navigateOnce(KEYBOARD) },
        onAppearance = { nav.navigateOnce(APPEARANCE) },
        onAudioQuality = { nav.navigateOnce(AUDIO_QUALITY) },
        canSetQuality = signedIn &&
            appSession.runtimeOrNull?.capabilities?.supportsQualitySelection == true,
        onDone = onDone,
        onBack = onBack,
        onKeypadBackOverride = onKeypadBackOverride
    )
}

/** Back returns to the page that opened a settings screen, not always to Settings. */
private fun settingsBackLabel(
    nav: NavHostController,
    resources: android.content.res.Resources
): String = resources.getString(
    when (nav.previousBackStackEntry?.destination?.route) {
        ONBOARDING, HELP -> R.string.welcome_title

        // Reached from the layout picker's guide button, so Back names that page, not Settings.
        KEYPAD_MODULE -> R.string.keyboard_layout_title

        else -> R.string.settings_title
    }
)

/**
 * The guide is a page of its own, reached from its Keyboard row and from the layout picker's guide
 * action, so Back names whichever page opened it.
 */
private fun keypadGuideBackLabel(
    nav: NavHostController,
    resources: android.content.res.Resources
): String = resources.getString(
    when (nav.previousBackStackEntry?.destination?.route) {
        KEYBOARD -> R.string.keyboard_title
        KEYPAD_MODULE -> R.string.keyboard_layout_title
        else -> R.string.settings_title
    }
)

/** The module picker is reached from setup and from the keypad settings page. */
private fun keypadModuleBackLabel(
    nav: NavHostController,
    resources: android.content.res.Resources
): String = resources.getString(
    when (nav.previousBackStackEntry?.destination?.route) {
        ONBOARDING, HELP -> R.string.welcome_title
        KEYBOARD -> R.string.settings_keypad
        else -> R.string.settings_title
    }
)
