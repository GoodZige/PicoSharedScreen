package com.picosharedscreen.spatialsync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.ButtonColors
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/**
 * Single Source of Truth for PICO OS 6 Spatial UI Consistency.
 *
 * Strict Visual Rules (shared identically across ControlWindow Studio Hub AND 3D Stage Floating Bars):
 *   1. Surfaces: Pure PICO OS 6 Frosted Alabaster Neutral Glass (`cs.fillSecondary`, `cs.fillTertiary`,
 *      `cs.fillLight`) — NEVER stark opaque white slabs or ad-hoc dark navy boxes.
 *   2. Primary / Active CTA: Native PICO Graphite Charcoal (`ButtonDefaults.buttonColors()` = `cs.fillPrimary`
 *      with crisp white content) — matches PICO OS 6's native `TabBar` & `SegmentControl` active state.
 *   3. Secondary / Neutral CTA: Soft Frosted Tonal Pill (`cs.fillTertiary` container + `cs.labelPrimary` text/icon).
 *   4. Destructive Action (`停止共享`): Subtle Tinted Red (`cs.error` 14% fill + `cs.error` content) everywhere.
 *   5. Semantic Accents: `cs.passable` (live/synced) & `cs.alert` (waiting/frozen) are ONLY used for calm
 *      7-8dp status dots — NEVER loud neon blue (`#2B6CF6`), neon green, or garish colored borders.
 */
object SpatialUi {
    val PanelRadius = 24.dp
    val CardRadius = 16.dp
    val PillShape = CircleShape
    val PanelShape = RoundedCornerShape(PanelRadius)
    val CardShape = RoundedCornerShape(CardRadius)

    /** 3D Floating Ornament Pill Shell (matches native PICO OS 6 frosted material window chrome). */
    val FloatingBarShellBg = Color(0xEAECEFF3)
    val FloatingBarShellBorder = Color(0xD9FFFFFF)

    /** Primary CTA: Official PICO OS 6 Graphite Charcoal pill with white foreground. */
    @Composable
    fun primaryButtonColors(): ButtonColors = ButtonDefaults.buttonColors()

    /** Secondary CTA: Calm PICO frosted tonal pill with dark graphite foreground. */
    @Composable
    fun secondaryButtonColors(): ButtonColors {
        val cs = PicoTheme.colorScheme
        return ButtonDefaults.buttonColors(
            containerColor = cs.fillTertiary,
            contentColor = cs.labelPrimary
        )
    }

    /** Destructive CTA (`停止共享`): Refined subtle red tint with PICO `cs.error` foreground. */
    @Composable
    fun destructiveButtonColors(): ButtonColors {
        val cs = PicoTheme.colorScheme
        return ButtonDefaults.buttonColors(
            containerColor = cs.error.copy(alpha = 0.14f),
            contentColor = cs.error
        )
    }

    /** Neutral circular IconButton: Frosted tonal circle matching secondary buttons. */
    @Composable
    fun neutralIconButtonColors(): ButtonColors {
        val cs = PicoTheme.colorScheme
        return IconButtonDefaults.iconButtonColors(
            containerColor = cs.fillTertiary,
            contentColor = cs.labelPrimary
        )
    }

    /** Active circular IconButton: PICO Graphite Charcoal circle with white icon. */
    @Composable
    fun activeIconButtonColors(): ButtonColors {
        val cs = PicoTheme.colorScheme
        return IconButtonDefaults.iconButtonColors(
            containerColor = cs.fillPrimary,
            contentColor = cs.labelPrimaryLight
        )
    }

    /** Destructive circular IconButton (`停止共享` on 3D floating bar): matches Hub destructive style! */
    @Composable
    fun destructiveIconButtonColors(): ButtonColors {
        val cs = PicoTheme.colorScheme
        return IconButtonDefaults.iconButtonColors(
            containerColor = cs.error.copy(alpha = 0.14f),
            contentColor = cs.error
        )
    }
}

enum class StatusTone { LIVE, WAITING, NEUTRAL }

/**
 * Unified PICO OS 6 status indicator pill (calm 7dp semantic dot + neutral label).
 */
@Composable
fun PicoStatusPill(
    text: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    dotSize: Dp = 7.dp
) {
    val cs = PicoTheme.colorScheme
    val dotColor = when (tone) {
        StatusTone.LIVE -> cs.passable
        StatusTone.WAITING -> cs.alert
        StatusTone.NEUTRAL -> cs.labelTertiary
    }
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(cs.fillTertiary)
            .border(1.dp, cs.dividerLine, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(dotSize)
                .background(dotColor, CircleShape)
        )
        Text(
            text = text,
            style = PicoTheme.typography.labelMedium,
            color = cs.labelPrimary
        )
    }
}
