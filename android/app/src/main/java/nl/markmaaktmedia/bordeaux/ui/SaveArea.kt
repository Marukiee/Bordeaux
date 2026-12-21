package nl.markmaaktmedia.bordeaux.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.markmaaktmedia.bordeaux.ExportState
import nl.markmaaktmedia.bordeaux.PhotosState
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.Problem
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import nl.markmaaktmedia.bordeaux.ui.components.GroupedRow
import nl.markmaaktmedia.bordeaux.ui.components.PillSpinner
import nl.markmaaktmedia.bordeaux.ui.components.PrimaryPillButton
import nl.markmaaktmedia.bordeaux.ui.components.RowIcon
import nl.markmaaktmedia.bordeaux.ui.components.SecondaryPillButton
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxMotion

/**
 * Save this photo (its slides, for a carousel), or all of them; below, what came out. The result only shows while the
 * photos, the settings and the slide counts are still the ones it was made with.
 */
@Composable
internal fun SaveArea(state: PhotosState, photo: PickedPhoto, settings: ExportSettings, saved: Boolean, actions: PhotosActions) {
    val export = state.export
    val working = export as? ExportState.Working
    val one = state.job(listOf(photo), settings)
    val all = state.job(state.photos, settings)
    val done = (export as? ExportState.Done)?.takeIf { it.job == one || (state.photos.size > 1 && it.job == all) }
    val slides = state.slidesOf(photo.uri)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimatedContent(working != null, transitionSpec = { fadeIn(BordeauxMotion.fadeSpec()) togetherWith fadeOut(BordeauxMotion.fadeSpec()) }, label = "save") { busy ->
            if (busy) {
                Row(Modifier.fillMaxWidth().height(SaveHeight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                    PillSpinner(size = 28.dp)
                    val total = working?.job?.sources?.size ?: 1
                    if (total > 1) Text(
                        stringResource(R.string.export_working, ((working?.done ?: 0) + 1).coerceAtMost(total), total),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val label = if (slides > 1) pluralStringResource(R.plurals.export_save_slides, slides, slides) else stringResource(R.string.export_save)
                    PrimaryPillButton(label, actions.save, Modifier.fillMaxWidth().height(SaveHeight), icon = BordeauxIcons.Save)
                    if (state.photos.size > 1) SecondaryPillButton(
                        stringResource(R.string.export_save_all, state.photos.size), actions.saveAll,
                        Modifier.fillMaxWidth().height(SaveHeight), icon = BordeauxIcons.Photos,
                    )
                }
            }
        }
        // Saved before, and nothing that changes the file has changed since: says so, until something does.
        AnimatedVisibility(saved && done == null && working == null, enter = fadeIn(BordeauxMotion.fadeSpec()) + expandVertically(), exit = fadeOut(BordeauxMotion.fadeSpec()) + shrinkVertically()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SavedTick(size = 18.dp)
                Text(stringResource(R.string.gallery_saved), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Only for what was chosen: in the same column as Save, at the same distance, and greyed out while saving.
        if (state.batch) {
            val busy = working != null
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryPillButton(stringResource(R.string.photos_remove), actions.remove, Modifier.weight(1f), icon = BordeauxIcons.Delete, enabled = !busy)
                SecondaryPillButton(stringResource(R.string.photos_clear), actions.clear, Modifier.weight(1f), icon = BordeauxIcons.Close, enabled = !busy)
            }
        }
        AnimatedVisibility(done != null, enter = fadeIn(BordeauxMotion.fadeSpec()) + expandVertically(), exit = fadeOut(BordeauxMotion.fadeSpec()) + shrinkVertically()) {
            // Keeps the last result on screen while it animates away.
            val last = remember { mutableStateOf(done) }
            if (done != null) last.value = done
            last.value?.let { ResultCard(it, Modifier.padding(top = 4.dp)) }
        }
    }
}

/** Where it went, whether every file kept its HDR, and Share for all of them at once, in order. */
@Composable
private fun ResultCard(done: ExportState.Done, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val results = done.results
    val checks = results.map { it.verification }
    val files = results.size
    val photos = done.job.sources.size
    val problems = checks.flatMap { it.problems }.distinct()
    val allHdr = files > 0 && checks.all { it.hdrOk }
    val noneHdr = checks.none { it.hdrExpected }
    val settings = done.job.settings
    val singles = done.job.sources.any { (done.job.slides[it] ?: 0) < 2 }
    val glowing = done.job.sources.any { done.job.settingsOf(it).look.glow != 0f }

    val lines = buildList {
        when {
            problems.isNotEmpty() -> Unit
            // "Border neutral" only where it is: a glowing or dimmed border was checked against its own value.
            allHdr && glowing -> add(if (checks.all { it.borderChecked }) R.string.export_hdr_ok_glow else R.string.export_hdr_ok_short)
            allHdr && files == 1 -> add(if (checks[0].borderChecked) R.string.export_hdr_ok else R.string.export_hdr_ok_short)
            allHdr -> add(if (checks.all { it.borderChecked }) R.string.export_hdr_ok_all else R.string.export_hdr_ok_short)
            noneHdr && !settings.look.keepHdr -> add(R.string.export_sdr_chosen)
            noneHdr && done.job.sources.all { done.job.settingsOf(it).hdrStrength <= 0f } -> add(R.string.export_sdr_strength)
            noneHdr && singles && !settings.format.keepsHdr -> add(R.string.export_sdr_story)
            noneHdr -> add(R.string.export_sdr_source)
        }
        problems.forEach {
            add(
                when (it) {
                    Problem.Unreadable, Problem.GainmapLost -> R.string.export_problem_lost
                    Problem.MetadataChanged -> R.string.export_problem_metadata
                    Problem.BorderNotNeutral -> R.string.export_problem_border
                    Problem.WrongSize -> R.string.export_problem_size
                },
            )
        }
    }.distinct()
    val mixed = problems.isEmpty() && !allHdr && !noneHdr

    GroupedRow(0, 1, modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                when {
                    problems.isNotEmpty() -> RowIcon(BordeauxIcons.Error, tint = colors.onErrorContainer, container = colors.errorContainer)
                    allHdr -> RowIcon(BordeauxIcons.Hdr, tint = colors.onPrimaryContainer, container = colors.primaryContainer)
                    else -> RowIcon(BordeauxIcons.Check)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            photos > 1 -> pluralStringResource(R.plurals.export_saved_photos, photos, photos)
                            files > 1 -> pluralStringResource(R.plurals.export_saved_slides, files, files)
                            else -> stringResource(R.string.export_saved)
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        if (files == 1) results[0].name else stringResource(R.string.export_folder),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1,
                    )
                }
                if (allHdr) HdrBadge(large = false, checked = true)
            }
            lines.forEach { line ->
                Text(
                    stringResource(line),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (line == R.string.export_problem_lost || line == R.string.export_problem_border) colors.error else colors.onSurfaceVariant,
                )
            }
            if (mixed) Text(
                stringResource(R.string.export_mixed, checks.count { it.hdrOk }, files),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryPillButton(stringResource(R.string.export_share), { share(context, results.map { it.uri }) }, Modifier.weight(1f), icon = BordeauxIcons.Share)
                SecondaryPillButton(
                    stringResource(R.string.export_open),
                    {
                        val view = Intent(Intent.ACTION_VIEW).setDataAndType(results[0].uri, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        runCatching { context.startActivity(view) }
                    },
                    Modifier.weight(1f),
                    icon = BordeauxIcons.OpenInNew,
                )
            }
        }
    }
}

/**
 * The share sheet with every file, in the order saved, so Instagram makes the carousel in that order. The grant goes
 * with the clip data: without it the receiving app may only be able to read the first.
 */
internal fun share(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    send.type = "image/jpeg"
    send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(send, null)) }
}
