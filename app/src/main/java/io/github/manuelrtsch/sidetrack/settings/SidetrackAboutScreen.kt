package io.github.manuelrtsch.sidetrack.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import hrln.interactive.sidekit.design.components.SidekitCard
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.BuildConfig
import io.github.manuelrtsch.sidetrack.Diagnostics
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.github.manuelrtsch.sidetrack.ui.InlineLinkArrowSize
import io.github.manuelrtsch.sidetrack.ui.LinkArrow

/** Where Sidetrack's source lives; the author row's "Source code" opens it in a browser. */
internal const val SOURCE_CODE_URL = "https://github.com/manuel-rtsch/Sidetrack"

/** Sidetrack builds against a fork of Sidekit; the Sidekit card opens the fork. */
internal const val SIDEKIT_URL = "https://github.com/manuel-rtsch/Sidekit"

/** The Author card opens the author's GitHub profile. */
internal const val AUTHOR_URL = "https://github.com/manuel-rtsch"

/**
 * Hands a page to whatever browser the device has. A ROM without one leaves the press with
 * nothing to do — there is no notice bar on the About page and nothing to undo — so the missing
 * activity is swallowed rather than crashing the app the user is reading about it in.
 */
internal fun openPage(context: Context, url: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: ActivityNotFoundException) {
        // No browser installed.
    }
}

internal fun openSourceCode(context: Context) = openPage(context, SOURCE_CODE_URL)

/** The git-describe tail Gradle puts behind the tag, plus the build-type suffixes. */
private val buildSuffix = Regex("""-\d+-g[0-9a-f]+(?:-dirty)?$""")

/**
 * The tag part of the Gradle version name: `0.3.5-11-g55e317f-dirty-dev` becomes `0.3.5`.
 * The About page shows this, so the screenshot does not change with every build; the commit
 * count and hash are revealed only when the version row is clicked.
 */
internal fun plainVersionName(versionName: String): String = versionName
    .removeSuffix("-dev")
    .removeSuffix("-demo")
    .replace(buildSuffix, "")
    .removeSuffix("-dirty")
    .ifBlank { versionName }

/**
 * Version, what changed, author, the Sidekit SDK Sidetrack is built on, and the licences of
 * everything it ships. Reached from Settings rather than crowding the settings list itself.
 */
@Composable
fun SidetrackAboutScreen(
    onBack: () -> Unit,
    backLabel: String? = null,
    onChangelog: () -> Unit,
    onLicences: () -> Unit
) {
    val context = LocalContext.current
    val resources = context.resources
    val packageInfo =
        remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    val versionName = packageInfo.versionName.orEmpty()
    val versionCode = packageInfo.longVersionCode
    val listState = rememberLazyListState()
    // Rows and link cards are the page's focus stops, so Sidekit's list scrolls by chasing focus
    // just as it does on Settings. The first row takes focus on entry.
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { ignoreFailure { first.requestFocus() } }
    // The build number stays out of the screenshot: the plain tag is enough until it is asked
    // for, and a commit-count build number would change the image on every build.
    var showBuild by rememberSaveable { mutableStateOf(false) }
    // One local provider query per visit, not per recomposition: whether there is anything to send
    // decides what the row says, and offering a share sheet that opens empty is worse than saying
    // so on the row.
    val share = remember(context) {
        runCatching { Diagnostics.shareIntent(context) }.getOrNull()
    }

    SidekitScaffold(
        title = resources.getString(R.string.about_title),
        actions = sidetrackBack(backLabel ?: resources.getString(R.string.settings_title), onBack)
    ) { padding ->
        SidekitList(padding, state = listState) {
            // The conditional build line shifts the fade slot, so count rows as they register.
            var rowIndex = 0
            fun LazyListScope.row(key: String, content: @Composable (Modifier) -> Unit) {
                val index = rowIndex++
                item(key = key) { content(Modifier.listFade(listState, index)) }
            }

            row("version") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.about_version),
                    modifier.focusRequester(first),
                    secondary = resources.getString(
                        R.string.about_version_name,
                        plainVersionName(versionName)
                    ),
                    secondaryToEnd = true,
                    onClick = { showBuild = !showBuild }
                )
            }
            if (showBuild) {
                row("build") { modifier ->
                    SidekitText(
                        resources.getString(R.string.about_build, versionCode),
                        modifier.padding(horizontal = 18.dp),
                        style = SidekitTheme.typography.caption,
                        color = SidekitTheme.colors.surfaceA6,
                        maxLines = Int.MAX_VALUE
                    )
                }
            }
            row("changelog") { modifier ->
                // What changed, from 0.4.0 on: the version row says which build this is, and this
                // row says what that build brought.
                SidetrackItem(
                    resources.getString(R.string.about_changelog),
                    modifier,
                    showLinkArrow = true,
                    onClick = onChangelog
                )
            }
            row("source") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.about_source),
                    modifier,
                    showLinkArrow = true,
                    onClick = { openSourceCode(context) }
                )
            }
            row("author") { modifier ->
                AboutCard(
                    resources.getString(R.string.about_author),
                    modifier,
                    onClick = { openPage(context, AUTHOR_URL) }
                ) {
                    SidekitText(
                        "Manuel Rottschäfer",
                        style = SidekitTheme.typography.label,
                        maxLines = Int.MAX_VALUE
                    )
                    SidekitText(
                        "github.com/manuel-rtsch",
                        style = SidekitTheme.typography.caption,
                        color = SidekitTheme.colors.surfaceA6,
                        maxLines = Int.MAX_VALUE
                    )
                }
            }
            row("sidekit") { modifier ->
                AboutCard(
                    resources.getString(R.string.about_sidekit),
                    modifier,
                    onClick = { openPage(context, SIDEKIT_URL) }
                ) {
                    SidekitText(
                        // 1.12.0 is this fork's version, not Harlen Postill's upstream release.
                        resources.getString(
                            R.string.about_sidekit_sdk,
                            BuildConfig.SIDEKIT_VERSION
                        ),
                        style = SidekitTheme.typography.label,
                        maxLines = Int.MAX_VALUE
                    )
                    SidekitText(
                        resources.getString(R.string.about_sidekit_fork),
                        style = SidekitTheme.typography.label,
                        maxLines = Int.MAX_VALUE
                    )
                    SidekitText(
                        "github.com/manuel-rtsch/Sidekit",
                        style = SidekitTheme.typography.caption,
                        color = SidekitTheme.colors.surfaceA6,
                        maxLines = Int.MAX_VALUE
                    )
                }
            }
            // Nothing to send means no row: an inline sentence sat in the trailing value's slot
            // and, because an end-aligned value keeps its slot by weight, took the label's width
            // with it — leaving a dead row that could only name itself.
            if (share != null) {
                row("diagnostics") { modifier ->
                    // The reports a user can actually send: the two files under Download/Sidetrack.
                    // The row is the whole instruction, so a bug report no longer needs adb or a
                    // path.
                    SidetrackItem(
                        resources.getString(R.string.about_diagnostics),
                        modifier,
                        showLinkArrow = true,
                        onClick = {
                            ignoreFailure {
                                context.startActivity(Intent.createChooser(share, null))
                            }
                        }
                    )
                }
            }
            row("licenses") { modifier ->
                // The table grew past the page: a six-entry table at the bottom of About was the
                // one item the list fade could not dim. Each licence now has its own box on its
                // own page, where it fades like a row.
                SidetrackItem(
                    resources.getString(R.string.about_licenses),
                    modifier,
                    showLinkArrow = true,
                    onClick = onLicences
                )
            }
        }
    }
}

/**
 * The About page's header-subtitle box: a headline over the lines that describe it. [onClick]
 * makes the whole card the link, so the card is also the row's keypad focus stop.
 */
@Composable
private fun AboutCard(
    title: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    body: @Composable ColumnScope.() -> Unit
) {
    SidekitCard(modifier.fillMaxWidth(), onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SidekitText(title, Modifier.weight(1f), style = SidekitTheme.typography.headline)
                // The card opens a page, so it carries the same arrow the link rows do.
                LinkArrow(size = InlineLinkArrowSize, tint = SidekitTheme.colors.surfaceA6)
            }
            body()
        }
    }
}
