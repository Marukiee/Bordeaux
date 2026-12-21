package nl.markmaaktmedia.bordeaux.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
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
import nl.markmaaktmedia.bordeaux.ui.components.SlideHost
import nl.markmaaktmedia.bordeaux.ui.settings.SettingsPage
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.markupdate.UpdateState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // The settings page that is open, or null for the overview. Kept over a rotation, like the tab.
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }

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
    val holder = rememberSaveableStateHolder()

    // Also when the app has been in memory for days; the updater keeps track of whether a check is due.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { context.graph.updater.checkIfDueAsync() }
    // Notifications are only for the updater: when Android wants the install confirmed while Bordeaux is not in front.
    // Asked when an update starts, as Keeper asks right before it converts; Android itself stops asking after two no's.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    // Mapped first, so the progress of a download does not recompose the whole app.
    val downloading by remember(context) {
        context.graph.updater.state.map { it is UpdateState.Downloading }.distinctUntilChanged()
    }.collectAsState(false)
    LaunchedEffect(downloading) {
        if (downloading && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val settings by vm.settings.collectAsState()
    val saved by vm.saved.collectAsState()
    val start by remember(context) { context.graph.prefs.galleryStart }.collectAsState(null)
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

    val items = listOf(
        NavItem(stringResource(R.string.nav_photos), { BordeauxIcons.Photos }),
        NavItem(stringResource(R.string.nav_settings), { BordeauxIcons.Settings }, { BordeauxIcons.SettingsFilled }),
    )
    // In the gallery with photos chosen, back lets go of them first, as in the phone's own gallery.
    BackHandler(enabled = tab == 0 && !state.editing && state.chosen.isNotEmpty()) { vm.clear() }

    val padding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 112.dp)
    val motion = MaterialTheme.motionScheme

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        // Between the tabs a fade-through, as in MarkMySteps. Within a tab a page slides over the one it came from, and
        // the back gesture pulls it away under the thumb (SlideHost).
        AnimatedContent(
            targetState = tab,
            transitionSpec = { (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.96f)) togetherWith fadeOut(motion.fastEffectsSpec()) },
            label = "tab",
        ) { currentTab ->
            when (currentTab) {
                0 -> holder.SaveableStateProvider("photos") {
                    SlideHost(
                        open = if (state.editing) Unit else null,
                        onClose = { vm.edit(false) },
                        base = {
                            GalleryScreen(
                                chosen = state.chosen,
                                unreadable = state.unreadable,
                                saved = saved,
                                start = start,
                                thumbs = thumbs,
                                onOpen = vm::open,
                                onToggle = vm::toggle,
                                onClear = vm::clear,
                                onNext = { vm.edit(true) },
                                onSystemPicker = openSystemPicker,
                            )
                        },
                        over = { PhotosScreen(state, settings, saved, thumbs, actions, padding) },
                    )
                }
                else -> SlideHost(
                    open = page,
                    onClose = { page = null },
                    base = { SettingsScreen({ page = it }, padding) },
                    over = { SettingsPageScreen(it, { page = it }, { page = null }, padding) },
                )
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
