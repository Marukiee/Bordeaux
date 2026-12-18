package nl.markmaaktmedia.bordeaux.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One tab: its name and icon, and a filled icon for when it is open (the plain one when there is none). */
class NavItem(val label: String, val icon: @Composable () -> Painter, val selectedIcon: (@Composable () -> Painter)? = null)

/** One fixed motion for the pill going to another tab, so a single tap and quick taps back and forth look the same. */
private val NavEase = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val NavMillis = 260

/**
 * The floating toolbar of MarkMySteps: the tabs in one light capsule with a soft shadow (it stands off whatever scrolls
 * under it), the open one widening into a pill in the accent with its name.
 */
@Composable
fun FloatingNavBar(items: List<NavItem>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier,
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = cs.surfaceContainerHighest),
        expandedShadowElevation = 8.dp,
    ) {
        items.forEachIndexed { i, item ->
            val on = i == selectedIndex
            // The accent itself fades out: towards plain transparent (black) it would pass through brown.
            val bg by animateColorAsState(if (on) cs.primary else cs.primary.copy(alpha = 0f), tween(NavMillis, easing = NavEase), label = "navBg")
            // The icon's colour moves with the pill, so it never turns white on beige before the pill is there.
            val fg by animateColorAsState(if (on) cs.onPrimary else cs.onSurfaceVariant, tween(NavMillis, easing = NavEase), label = "navFg")
            Row(
                // No ripple: the pill moving over is the answer to the tap.
                Modifier.height(48.dp).clip(CircleShape).background(bg)
                    .bouncyClickable(role = Role.Tab, rippled = false) {
                        if (!on) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(i)
                    }
                    .semantics { contentDescription = item.label; selected = on }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (on) (item.selectedIcon ?: item.icon)() else item.icon(), null, tint = fg, modifier = Modifier.size(22.dp))
                AnimatedVisibility(
                    visible = on,
                    // The pill grows out of its middle, both sides at once, while icon and label stay together.
                    enter = expandHorizontally(tween(NavMillis, easing = NavEase), expandFrom = Alignment.CenterHorizontally) +
                        fadeIn(tween(200, delayMillis = 60)),
                    exit = shrinkHorizontally(tween(NavMillis, easing = NavEase), shrinkTowards = Alignment.CenterHorizontally) +
                        fadeOut(tween(120)),
                ) {
                    Text(
                        item.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight(650), fontSize = 14.sp),
                        color = cs.onPrimary,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}
