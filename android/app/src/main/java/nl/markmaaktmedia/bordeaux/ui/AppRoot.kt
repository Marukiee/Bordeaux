package nl.markmaaktmedia.bordeaux.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.markmaaktmedia.bordeaux.MainViewModel
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.graph
import nl.markmaaktmedia.bordeaux.ui.components.PillNavItem
import nl.markmaaktmedia.bordeaux.ui.components.PillNavigationBar
import nl.markmaaktmedia.bordeaux.ui.settings.SettingsPage
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // The settings page that is open, or null for the overview.
    var page by remember { mutableStateOf<SettingsPage?>(null) }

    // The system Photo Picker: no storage permission, and the person sees only what they chose to share.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MainViewModel.MAX_PHOTOS)) { uris ->
        vm.add(uris)
    }
    val openPicker = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    // Also when the app has been in memory for days; the updater keeps track of whether a check is due.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { context.graph.updater.checkIfDueAsync() }

    // Appearance belongs to Look and goes back there; every other page goes back to the overview.
    val pageBack: () -> Unit = { page = if (page == SettingsPage.Appearance) SettingsPage.Look else null }
    BackHandler(enabled = tab == 1 && page != null) { pageBack() }

    val items = listOf(
        PillNavItem(stringResource(R.string.nav_photos), { BordeauxIcons.Photos }),
        PillNavItem(stringResource(R.string.nav_settings), { BordeauxIcons.Settings }, { BordeauxIcons.SettingsFilled }),
    )
    val padding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 112.dp)

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        AnimatedContent(
            targetState = tab to (if (tab == 1) page else null),
            transitionSpec = { (slideInVertically { it / 12 } + fadeIn()) togetherWith fadeOut() },
            label = "screen",
        ) { (currentTab, currentPage) ->
            when {
                currentTab == 0 -> PhotosScreen(
                    state = state,
                    onPick = openPicker,
                    onSelect = vm::select,
                    onRemove = vm::remove,
                    onClear = vm::clear,
                    contentPadding = padding,
                )
                currentPage != null -> SettingsPageScreen(currentPage, { page = it }, pageBack, padding)
                else -> SettingsScreen({ page = it }, padding)
            }
        }
        PillNavigationBar(
            items = items,
            selectedIndex = tab,
            onSelect = { tab = it; page = null },
            // As in Tandem and Keeper: 20 dp from the sides, not to the edge.
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}
