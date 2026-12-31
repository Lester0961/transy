package app.transy.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.transy.R
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

@Composable
fun IconAction(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(icon), stringResource(label)) }
}

/**
 * The frame of every screen. [content] fills the whole page and scrolls beneath the glass, so it must apply the
 * given padding inside its scrolling area.
 *
 * @param scrolled whether content is beneath the top bar, which then turns to glass.
 * @param dock the controls on the floating glass panel at the bottom.
 * @param floating one small control just above the dock.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    titleModifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    scrolled: () -> Boolean = { false },
    actions: @Composable () -> Unit = {},
    dock: (@Composable () -> Unit)? = null,
    titleColor: Color = LocalPalette.current.ink,
    floating: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val source = rememberHazeState()
    val beneath by remember(scrolled) { derivedStateOf(scrolled) }
    val frost by animateFloatAsState(if (beneath) 1f else 0f, tween(200), label = "top bar glass")
    CompositionLocalProvider(LocalGlassSource provides source) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = LocalPalette.current.ink,
            topBar = {
                Box {
                    if (beneath || frost > 0f) {
                        Box(Modifier.matchParentSize().graphicsLayer { alpha = frost }.glass(RectangleShape))
                    }
                    TopAppBar(
                        title = { Text(title, titleModifier, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        navigationIcon = { if (onBack != null) IconAction(R.drawable.ic_back, R.string.back, onBack) },
                        actions = { actions() },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent,
                        ),
                    )
                }
            },
            floatingActionButton = floating,
            floatingActionButtonPosition = FabPosition.Center,
            bottomBar = {
                if (dock != null) {
                    Box(Modifier.navigationBarsPadding().padding(12.dp)) {
                        GlassSurface(Modifier.fillMaxWidth(), content = dock)
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().hazeSource(source).pageLight()) { content(padding) }
        }
    }
}

/** This padding with room at the sides, for lists that scroll beneath the bars. */
fun PaddingValues.around(horizontal: Dp, vertical: Dp = 0.dp) = PaddingValues(
    start = horizontal,
    end = horizontal,
    top = calculateTopPadding() + vertical,
    bottom = calculateBottomPadding() + vertical,
)

/** Lets scrolled text fade out at the top edge instead of being cut through. */
fun Modifier.fadeTop(visible: () -> Boolean): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (visible()) {
            val fade = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = 28.dp.toPx())
            drawRect(fade, blendMode = BlendMode.DstIn)
        }
    }

/** 75_000 -> "1:15", with hours only when needed. */
fun formatTime(ms: Long): String {
    val seconds = ms / 1000
    val (h, m, s) = Triple(seconds / 3600, seconds / 60 % 60, seconds % 60)
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
