package nl.markmaaktmedia.bordeaux.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.border.BorderLayout
import nl.markmaaktmedia.bordeaux.border.CarouselLayout
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.ExportSize
import nl.markmaaktmedia.bordeaux.border.Format
import nl.markmaaktmedia.bordeaux.border.SlideFit
import nl.markmaaktmedia.bordeaux.border.SlideJoin
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import nl.markmaaktmedia.bordeaux.ui.components.BordeauxIconButton
import nl.markmaaktmedia.bordeaux.ui.components.ContentRow
import nl.markmaaktmedia.bordeaux.ui.components.SectionHeader
import nl.markmaaktmedia.bordeaux.ui.components.SegmentedPillRow
import nl.markmaaktmedia.bordeaux.ui.components.SettingsGroup
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxMotion
import java.text.NumberFormat
import kotlin.math.roundToInt

/**
 * For a wide photo: one file, or a carousel of slides. The carousel's own choices (how many, whole or filled, seamless
 * or framed) only show once it is chosen.
 */
@Composable
internal fun PanoramaControls(photo: PickedPhoto, slides: Int, settings: ExportSettings, actions: PhotosActions) {
    val carousel = slides >= CarouselLayout.MIN_SLIDES
    val rows = if (carousel) 4 else 1
    Column {
        SectionHeader(stringResource(R.string.panorama_title), top = 4.dp)
        SettingsGroup(Modifier.animateContentSize(BordeauxMotion.spatial())) {
            ContentRow(0, rows, BordeauxIcons.Carousel, stringResource(R.string.panorama_post_as)) {
                val names = mapOf(false to stringResource(R.string.panorama_single), true to stringResource(R.string.panorama_carousel))
                SegmentedPillRow(listOf(false, true), carousel, { names.getValue(it) }, { on ->
                    actions.setSlides(if (on) CarouselLayout.suggested(photo.width, photo.height, settings.format) else 0)
                }, equalWidth = true)
            }
            if (carousel) {
                ContentRow(1, rows, BordeauxIcons.Columns, stringResource(R.string.slides_title)) {
                    SlideStepper(slides, CarouselLayout.maxSlides(photo.width, photo.height, settings.format), actions.setSlides)
                }
                ContentRow(2, rows, BordeauxIcons.FitScreen, stringResource(R.string.fit_title)) {
                    val names = mapOf(SlideFit.Whole to stringResource(R.string.fit_whole), SlideFit.Fill to stringResource(R.string.fit_fill))
                    SegmentedPillRow(SlideFit.entries, settings.fit, { names.getValue(it) }, actions.setFit, equalWidth = true)
                }
                ContentRow(3, rows, BordeauxIcons.Panorama, stringResource(R.string.join_title)) {
                    val names = mapOf(SlideJoin.Seamless to stringResource(R.string.join_seamless), SlideJoin.Framed to stringResource(R.string.join_framed))
                    SegmentedPillRow(SlideJoin.entries, settings.join, { names.getValue(it) }, actions.setJoin, equalWidth = true)
                }
            }
        }
    }
}

/** Fewer, the count, more. A tick at each step, as on the width slider. */
@Composable
private fun SlideStepper(count: Int, max: Int, onChange: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    fun change(to: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        onChange(to)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BordeauxIconButton(
            BordeauxIcons.Minus, stringResource(R.string.slides_fewer), { change(count - 1) },
            enabled = count > CarouselLayout.MIN_SLIDES, background = colors.surfaceContainerHigh, tint = colors.onSurface,
        )
        Text(
            pluralStringResource(R.plurals.slides_count, count, count),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        BordeauxIconButton(
            BordeauxIcons.Add, stringResource(R.string.slides_more), { change(count + 1) },
            enabled = count < max, background = colors.surfaceContainerHigh, tint = colors.onSurface,
        )
    }
}

/** Width, colour, format and size of the border, right under the photo they change. Size is for single photos. */
@Composable
internal fun BorderControls(
    fraction: Float,
    onFraction: (Float) -> Unit,
    onFractionDone: () -> Unit,
    settings: ExportSettings,
    carousel: Boolean,
    actions: PhotosActions,
) {
    val rows = if (carousel) 3 else 4
    Column {
        SectionHeader(stringResource(R.string.border_title), top = 4.dp)
        SettingsGroup(Modifier.animateContentSize(BordeauxMotion.spatial())) {
            ContentRow(0, rows, BordeauxIcons.Border, stringResource(R.string.border_width)) {
                BorderWidthSlider(fraction, onFraction, onFractionDone)
            }
            ContentRow(1, rows, BordeauxIcons.Fill, stringResource(R.string.border_colour)) {
                val names = mapOf(
                    android.graphics.Color.WHITE to stringResource(R.string.colour_white),
                    android.graphics.Color.BLACK to stringResource(R.string.colour_black),
                )
                SegmentedPillRow(names.keys.toList(), settings.look.color, { names.getValue(it) }, actions.setColour, equalWidth = true)
            }
            ContentRow(2, rows, BordeauxIcons.AspectRatio, stringResource(R.string.format_title)) {
                FormatChoice(settings.format, carousel, actions.setFormat)
            }
            if (!carousel) ContentRow(3, rows, BordeauxIcons.Quality, stringResource(R.string.export_size)) {
                val names = mapOf(
                    ExportSize.Instagram to stringResource(R.string.size_instagram),
                    ExportSize.Full to stringResource(R.string.size_full),
                )
                SegmentedPillRow(ExportSize.entries, settings.size, { names.getValue(it) }, actions.setSize, equalWidth = true)
            }
        }
    }
}

/** The shapes on offer: all of them for one photo, the feed shapes for a carousel. A line says what the odd ones do. */
@Composable
private fun FormatChoice(format: Format, carousel: Boolean, onSelect: (Format) -> Unit) {
    val options = if (carousel) listOf(Format.FourFive, Format.ThreeFour, Format.Square) else Format.entries
    val selected = if (carousel) format.forSlides else format
    val original = stringResource(R.string.format_original)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SegmentedPillRow(options, selected, { formatLabel(it, original) }, onSelect, equalWidth = true)
        val note = when {
            carousel -> null
            selected == Format.Original -> R.string.format_original_note
            selected == Format.Story -> R.string.format_story_note
            else -> null
        }
        if (note != null) Text(
            stringResource(note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun formatLabel(format: Format, original: String): String = when (format) {
    Format.Original -> original
    Format.FourFive -> "4:5"
    Format.ThreeFour -> "3:4"
    Format.Square -> "1:1"
    Format.Story -> "9:16"
}

/** 0 to 20% of the short side in whole steps, with a tick at each step and a firmer one at the ends. */
@Composable
private fun BorderWidthSlider(fraction: Float, onChange: (Float) -> Unit, onFinished: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val stops = BorderLayout.WIDTH_STOPS
    val last = stops.lastIndex
    val at = BorderLayout.nearestStop(fraction)
    val format = rememberPercentFormat()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(format(stops[0]), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(format(fraction * 100), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(format(stops[last]), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = at.toFloat(),
            onValueChange = {
                val index = it.roundToInt().coerceIn(0, last)
                if (index != at) {
                    haptics.performHapticFeedback(if (index == 0 || index == last) HapticFeedbackType.SegmentTick else HapticFeedbackType.SegmentFrequentTick)
                    onChange(stops[index] / 100f)
                }
            },
            onValueChangeFinished = onFinished,
            valueRange = 0f..last.toFloat(),
            steps = last - 1,
        )
    }
}

/** "2.5%" or "2,5%", as the phone writes numbers; whole numbers without a decimal. */
@Composable
private fun rememberPercentFormat(): (Float) -> String {
    val locale = LocalConfiguration.current.locales[0]
    val template = stringResource(R.string.border_width_value)
    return remember(locale, template) {
        val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }
        val format: (Float) -> String = { percent -> template.format(number.format(percent.toDouble())) }
        format
    }
}
