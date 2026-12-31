package app.transy.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.transy.R

/** Set while screens change into each other; absent when a screen is shown on its own. */
@OptIn(ExperimentalSharedTransitionApi::class)
class ScreenChange(val shared: SharedTransitionScope, val screen: AnimatedVisibilityScope)

val LocalScreenChange = compositionLocalOf<ScreenChange?> { null }

/** Elements with the same [key] on two screens turn into each other when the screen changes. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.becomes(key: String, millis: Int): Modifier {
    val change = LocalScreenChange.current ?: return this
    return with(change.shared) {
        this@becomes.sharedBounds(
            rememberSharedContentState(key),
            change.screen,
            boundsTransform = BoundsTransform { _, _ -> tween(millis, easing = Settle) },
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        )
    }
}

/** Like [becomes], for text whose size differs between the screens: it is scaled, not laid out again. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.becomesText(key: String, millis: Int): Modifier {
    val change = LocalScreenChange.current ?: return this
    return with(change.shared) {
        this@becomesText.sharedBounds(
            rememberSharedContentState(key),
            change.screen,
            boundsTransform = BoundsTransform { _, _ -> tween(millis, easing = Settle) },
        )
    }
}

/** A small floating action above the dock. */
@Composable
fun GlassChip(@StringRes label: Int, @DrawableRes icon: Int = R.drawable.ic_down, onClick: () -> Unit) {
    GlassSurface(shape = CircleShape) {
        Row(
            Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(start = 14.dp, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, Modifier.size(20.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The main action of a dock. It gives a little when pressed. */
@Composable
fun PillButton(
    text: String,
    @DrawableRes icon: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LocalPalette.current.accent,
) {
    val palette = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(100), label = "press")
    Button(
        onClick,
        modifier.heightIn(min = 52.dp).graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = palette.onAccent,
            disabledContainerColor = palette.ink.copy(alpha = 0.12f),
            disabledContentColor = palette.ink,
        ),
        contentPadding = PaddingValues(horizontal = 24.dp),
        interactionSource = touch,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.padding(end = 8.dp).size(22.dp))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Corners of each half of the icon in a 24 x 24 box, clockwise from the top left. The halves of the triangle meet.
private val playHalves = listOf(
    listOf(Offset(8f, 5f), Offset(13.5f, 8.5f), Offset(13.5f, 15.5f), Offset(8f, 19f)),
    listOf(Offset(13.5f, 8.5f), Offset(19f, 12f), Offset(19f, 12f), Offset(13.5f, 15.5f)),
)
private val pauseHalves = listOf(
    listOf(Offset(6f, 5f), Offset(10f, 5f), Offset(10f, 19f), Offset(6f, 19f)),
    listOf(Offset(14f, 5f), Offset(18f, 5f), Offset(18f, 19f), Offset(14f, 19f)),
)

/** A play triangle that splits into pause bars. The button around it carries the label. */
@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) {
    val split by animateFloatAsState(if (playing) 1f else 0f, tween(180, easing = Settle), label = "play pause")
    val color = LocalContentColor.current
    Canvas(modifier.size(24.dp)) {
        val unit = size.width / 24f
        for ((play, pause) in playHalves.zip(pauseHalves)) {
            val path = Path()
            play.zip(pause).forEachIndexed { index, (from, to) ->
                val corner = lerp(from, to, split) * unit
                if (index == 0) path.moveTo(corner.x, corner.y) else path.lineTo(corner.x, corner.y)
            }
            path.close()
            drawPath(path, color)
        }
    }
}
