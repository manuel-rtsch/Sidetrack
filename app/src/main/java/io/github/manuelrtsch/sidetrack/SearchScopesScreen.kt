package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon

/** Lets the user choose which search categories are queried without hiding them in Options. */
@Composable
fun SearchScopesScreen(
    search: SearchUiState,
    chrome: ChromeUiState,
    supportedScopes: Set<SearchScope> = SearchScope.entries.toSet(),
    onBack: () -> Unit,
    onToggleScope: (SearchScope) -> Unit,
    onNowPlaying: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    val baseActions =
        remember {
            listOf(sidetrackBack(resources.getString(R.string.action_search), onBack).first())
        }
    val actions =
        sidetrackActions(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            baseActions,
            onUndoQueueReplace,
            resources = LocalContext.current.resources
        )
    SidekitScaffold(
        title = resources.getString(R.string.search_in),
        actions = actions,
        options = sidetrackOptions(resources, onNowPlaying = onNowPlaying)
    ) { padding ->
        val listState = rememberLazyListState()
        SidekitList(padding, state = listState) {
            item(key = "label") {
                SectionLabel(resources.getString(R.string.search_categories))
            }
            SearchScope.entries.forEachIndexed { index, scope ->
                item(key = scope.name) {
                    // An unanswerable category is shown, not hidden: the list keeps its shape on
                    // every service, and "Not available" explains it instead of a gap.
                    val available = scope in supportedScopes
                    val included = available && scope in search.searchScopes
                    // Never turn the last category off: the page has no list without one. The row
                    // stays focusable so its checked, disabled state is still announced.
                    val locked = included &&
                        search.searchScopes.count { it in supportedScopes } == 1
                    SidetrackItem(
                        scope.label.asString(),
                        modifier = Modifier.listFade(listState, index + 1)
                            .semantics { if (locked || !available) disabled() },
                        secondary = when {
                            !available -> resources.getString(R.string.filter_not_available)
                            locked -> resources.getString(R.string.search_scope_required)
                            included -> resources.getString(R.string.toggle_on)
                            else -> resources.getString(R.string.toggle_off)
                        },
                        secondaryToEnd = true,
                        icon = if (included) SidekitIcon.Check else null,
                        toggleable = included,
                        toggleRole = Role.Checkbox,
                        onClick = { if (available && !locked) onToggleScope(scope) }
                    )
                }
            }
        }
    }
}
