package nl.markmaaktmedia.bordeaux.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import nl.markmaaktmedia.bordeaux.photo.MediaThumbs
import nl.markmaaktmedia.bordeaux.ui.components.FloatingNavBar
import nl.markmaaktmedia.bordeaux.ui.components.NavItem
import nl.markmaaktmedia.bordeaux.ui.settings.SettingsPage
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxMotion

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // The settings page that is open, or null for the overview.
    var page by remember { mutableStateOf<SettingsPage?>(null) }

    // Android's Photo Picker, for cloud photos and for when the gallery has no access. Opens the editor on what it returns.
    val systemPick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MainViewModel.MAX_PHOTOS)) { uris ->
        vm.add(uris)
    }
    val openSystemPicker = { systemPick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    // Kept here, so the thumbnails are still there when the gallery comes back from the editor or from Settings.
    val thumbs = remember(context) { MediaThumbs(context.contentResolver) }
    // Photos shared from another app open on the Photos tab, whichever tab was open.
    LaunchedEffect(vm) { vm.openEditor.collect { tab = 0; page = null } }
    // The gallery's filter and place in the list survive a trip to Settings.
    val saved = rememberSaveableStateHolder()

    // Also when the app has been in memory for days; the updater keeps track of whether a check is due.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { context.graph.updater.checkIfDueAsync() }

    val settings by vm.settings.collectAsState()
    val actions = remember(vm) {
        PhotosActions(
            pick = { vm.edit(false) },
            back = { vm.edit(false) },
            select = vm::select,
            remove = vm::remove,
            clear = vm::clear,
            setFraction = { vm.setFraction(it) },
            setColour = { vm.setColour(it) },
            setSize = { vm.setSize(it) },
            setFormat = { vm.setFormat(it) },
            setStrength = vm::setStrength,
            setGlow = vm::setGlow,
            setSlides = vm::setSlides,
            setFit = { vm.setFit(it) },
            setJoin = { vm.setJoin(it) },
            save = vm::export,
            saveAll = vm::exportAll,
            dismissError = vm::dismissExportError,
        )
    }

    val pageBack: () -> Unit = { page = null }
    BackHandler(enabled = tab == 1 && page != null) { pageBack() }
    BackHandler(enabled = tab == 0 && state.editing) { vm.edit(false) }

    val items = listOf(
        NavItem(stringResource(R.string.nav_photos), { BordeauxIcons.Photos }),
        NavItem(stringResource(R.string.nav_settings), { BordeauxIcons.Settings }, { BordeauxIcons.SettingsFilled }),
    )
    val padding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 112.dp)

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        AnimatedContent(
            targetState = tab to (if (tab == 1) page else null),
            transitionSpec = { (slideInVertically { it / 12 } + fadeIn()) togetherWith fadeOut() },
            label = "screen",
        ) { (currentTab, currentPage) ->
            when {
                currentTab == 0 -> saved.SaveableStateProvider("photos") {
                    // The editor lies over the gallery like a page on top, so the gallery keeps its place underneath.
                    Box(Modifier.fillMaxSize()) {
                        GalleryScreen(
                            chosen = state.chosen,
                            unreadable = state.unreadable,
                            thumbs = thumbs,
                            onToggle = vm::toggle,
                            onClear = vm::clear,
                            onNext = { vm.edit(true) },
                            onSystemPicker = openSystemPicker,
                        )
                        AnimatedVisibility(
                            state.editing,
                            enter = slideInVertically(BordeauxMotion.spatial()) { it / 12 } + fadeIn(BordeauxMotion.fadeSpec()),
                            exit = slideOutVertically(BordeauxMotion.spatial()) { it / 12 } + fadeOut(BordeauxMotion.fadeSpec()),
                        ) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                                PhotosScreen(state, settings, actions, padding)
                            }
                        }
                    }
                }
                currentPage != null -> SettingsPageScreen(currentPage, { page = it }, pageBack, padding)
                else -> SettingsScreen({ page = it }, padding)
            }
        }
        FloatingNavBar(
            items = items,
            selectedIndex = tab,
            onSelect = { tab = it; page = null },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp),
        )
    }
}
