package com.purerust.tube.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiDimens
import com.purerust.tube.ui.theme.OneUiMotion
import com.purerust.tube.ui.theme.OneUiPastelTone
import com.purerust.tube.ui.theme.OneUiShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Ambient Pastel Mesh Glow presets for One UI Viewing Area.
 */
enum class AmbientPastelMood {
    WARM_OFFICE,  // Butter Yellow + Blush Pink
    CLEAN_FOCUS,  // Mist Blue + Soft Lavender
    CALM_WELLNESS // Mint Sage + Mist Blue
}

/**
 * Bottom Navigation destinations (4 YouTube-aligned One UI tabs, no horizontal swipe).
 */
enum class OneUiNavTab(
    val label: String,
    val outlinedIcon: ImageVector,
    val filledIcon: ImageVector
) {
    DISCOVER("Khám phá", Icons.Outlined.Explore, Icons.Rounded.Explore),
    SHORTS("Shorts", Icons.Outlined.PlayCircle, Icons.Rounded.PlayCircle),
    LIBRARY("Thư viện", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary),
    ACCOUNT("Tài khoản", Icons.Outlined.AccountCircle, Icons.Rounded.AccountCircle)
}

/**
 * Scroll-linked state controller for Samsung One UI Expandable App Bar (240.dp -> 56.dp).
 */
@Stable
class OneUiAppBarState(
    private val maxOffsetPx: Float
) {
    private val offsetAnim = Animatable(0f)

    /** 0f = fully expanded (Viewing Area ~36%), 1f = fully collapsed (56.dp toolbar) */
    val collapseProgress: Float
        get() = if (maxOffsetPx <= 0f) 0f else (offsetAnim.value / maxOffsetPx).coerceIn(0f, 1f)

    val currentOffsetPx: Float
        get() = offsetAnim.value

    suspend fun expand() {
        offsetAnim.animateTo(
            targetValue = 0f,
            animationSpec = OneUiMotion.OneUiSheetSpring
        )
    }

    suspend fun collapse() {
        offsetAnim.animateTo(
            targetValue = maxOffsetPx,
            animationSpec = OneUiMotion.OneUiSheetSpring
        )
    }

    internal suspend fun snapDelta(deltaPx: Float): Float {
        val prev = offsetAnim.value
        val next = (prev + deltaPx).coerceIn(0f, maxOffsetPx)
        offsetAnim.snapTo(next)
        return next - prev
    }

    fun createNestedScrollConnection(
        scope: kotlinx.coroutines.CoroutineScope,
        canExpandOnPull: () -> Boolean = { true }
    ): NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // Scrolling up (negative y) collapses the expanded Viewing Area first
            if (available.y < 0f && offsetAnim.value < maxOffsetPx) {
                val delta = -available.y
                val prev = offsetAnim.value
                val next = (prev + delta).coerceIn(0f, maxOffsetPx)
                val consumed = next - prev
                scope.launch { offsetAnim.snapTo(next) }
                return Offset(0f, -consumed)
            }
            return Offset.Zero
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset {
            // Pull-to-expand: scrolling down at top of list smoothly re-expands App Bar
            if (available.y > 0f && canExpandOnPull() && offsetAnim.value > 0f) {
                val delta = -available.y
                val prev = offsetAnim.value
                val next = (prev + delta).coerceIn(0f, maxOffsetPx)
                val consumedDelta = prev - next
                scope.launch { offsetAnim.snapTo(next) }
                return Offset(0f, consumedDelta)
            }
            return Offset.Zero
        }
    }
}

@Composable
fun rememberOneUiAppBarState(
    expandedHeight: Dp = OneUiDimens.AppBarExpandedHeight,
    collapsedHeight: Dp = OneUiDimens.AppBarCollapsedHeight
): OneUiAppBarState {
    val density = LocalDensity.current
    val maxOffsetPx = with(density) { (expandedHeight - collapsedHeight).toPx() }
    return remember(maxOffsetPx) { OneUiAppBarState(maxOffsetPx) }
}

/**
 * Samsung One UI Tactile Press modifier:
 * - Scale-down to 0.97f in 100ms (PressEasing), spring back with OneUiPressSpring
 * - Built-in Ripple highlight clipped to target shape
 * - Native Haptic Tick feedback on press
 */
fun Modifier.oneUiPressable(
    enabled: Boolean = true,
    scaleDown: Float = 0.97f,
    shape: Shape = OneUiShapes.Pill,
    hapticEnabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val haptic = LocalHapticFeedback.current
    val colors = LocalOneUiColors.current

    val scale by animateFloatAsState(
        targetValue = when {
            isPressed && enabled -> scaleDown
            isFocused && enabled -> 1.02f
            else -> 1f
        },
        animationSpec = if (isPressed) {
            tween(
                durationMillis = OneUiMotion.PressDurationMs,
                easing = OneUiMotion.PressEasing
            )
        } else {
            OneUiMotion.OneUiPressSpring
        },
        label = "oneUiPressScale"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clip(shape)
        .then(
            if (isFocused && enabled) {
                Modifier.border(2.5.dp, colors.accent, shape)
            } else {
                Modifier
            }
        )
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = ripple(color = colors.textPrimary.copy(alpha = 0.14f)),
            onClick = {
                if (hapticEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
        )
}

/**
 * One UI Long-Pressable modifier for list items supporting Multi-Select activation.
 * Uses Ripple + Haptic (no shrink distortion on full-width Focus Block rows per One UI spec).
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.oneUiListRowClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val haptic = LocalHapticFeedback.current
    val colors = LocalOneUiColors.current

    this
        .then(
            if (isFocused) {
                Modifier
                    .background(colors.accent.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .border(2.dp, colors.accent, RoundedCornerShape(14.dp))
            } else {
                Modifier
            }
        )
        .combinedClickable(
            interactionSource = interactionSource,
            indication = ripple(color = colors.textPrimary.copy(alpha = 0.10f)),
            onClick = {
                onClick()
            },
            onLongClick = onLongClick?.let { handler ->
                {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    handler()
                }
            }
        )
}

/**
 * Ambient Pastel Mesh Blur radial glow orbs behind the Viewing Area.
 */
@Composable
fun OneUiAmbientMeshBackground(
    mood: AmbientPastelMood = AmbientPastelMood.CLEAN_FOCUS,
    modifier: Modifier = Modifier
) {
    val colors = LocalOneUiColors.current
    val orbAlpha = if (colors.isDark) 0.24f else 0.44f

    val (orb1, orb2, orb3) = if (colors.themeAccent != com.purerust.tube.ui.theme.OneUiThemeAccent.BLUE) {
        Triple(
            colors.themeAmbientOrb1,
            colors.themeAmbientOrb2,
            colors.themeAmbientOrb3
        )
    } else {
        when (mood) {
            AmbientPastelMood.WARM_OFFICE -> Triple(
                colors.pastelYellow.ambientOrb,
                colors.pastelPink.ambientOrb,
                colors.pastelBlue.ambientOrb
            )
            AmbientPastelMood.CLEAN_FOCUS -> Triple(
                colors.pastelBlue.ambientOrb,
                colors.pastelLavender.ambientOrb,
                colors.pastelMint.ambientOrb
            )
            AmbientPastelMood.CALM_WELLNESS -> Triple(
                colors.pastelMint.ambientOrb,
                colors.pastelBlue.ambientOrb,
                colors.pastelYellow.ambientOrb
            )
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Top-left soft pastel orb
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orb1.copy(alpha = orbAlpha), Color.Transparent),
                center = Offset(w * 0.16f, h * 0.22f),
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = Offset(w * 0.16f, h * 0.22f)
        )

        // Top-right soft pastel orb
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orb2.copy(alpha = orbAlpha * 0.92f), Color.Transparent),
                center = Offset(w * 0.86f, h * 0.30f),
                radius = w * 0.68f
            ),
            radius = w * 0.68f,
            center = Offset(w * 0.86f, h * 0.30f)
        )

        // Subtle center-bottom blend orb
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orb3.copy(alpha = orbAlpha * 0.55f), Color.Transparent),
                center = Offset(w * 0.48f, h * 0.82f),
                radius = w * 0.60f
            ),
            radius = w * 0.60f,
            center = Offset(w * 0.48f, h * 0.82f)
        )
    }
}

/**
 * Samsung One UI Expandable Scaffold:
 * - Viewing Area (Top ~36%: 240.dp expanded -> 56.dp collapsed) with Ambient Pastel Mesh Glow,
 *   large 34.sp title, concise subtitle, and bottom-of-header action toolbar.
 * - Interaction Area (Bottom ~64%): Scrollable Focus Blocks in natural thumb reach.
 * - Smooth scroll-linked collapse & pull-to-expand.
 */
@Composable
fun OneUiExpandableScaffold(
    title: String,
    subtitle: String,
    appBarState: OneUiAppBarState = rememberOneUiAppBarState(),
    ambientMood: AmbientPastelMood = AmbientPastelMood.CLEAN_FOCUS,
    canExpandOnPull: () -> Boolean = { true },
    toolbarLeading: (@Composable () -> Unit)? = null,
    toolbarActions: @Composable RowScope.() -> Unit = {},
    overrideTopBar: (@Composable () -> Unit)? = null,
    pinnedTopContent: (@Composable () -> Unit)? = null,
    floatingOverlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable (Modifier) -> Unit
) {
    val colors = LocalOneUiColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val nestedScrollConnection = remember(appBarState, canExpandOnPull) {
        appBarState.createNestedScrollConnection(scope, canExpandOnPull)
    }

    val progress = appBarState.collapseProgress
    val expandedAlpha = (1f - progress * 2.1f).coerceIn(0f, 1f)
    val collapsedAlpha = ((progress - 0.48f) * 2.1f).coerceIn(0f, 1f)
    val currentHeaderHeight = (OneUiDimens.AppBarExpandedHeight -
        with(density) { appBarState.currentOffsetPx.toDp() })
        .coerceAtLeast(OneUiDimens.AppBarCollapsedHeight)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .nestedScroll(nestedScrollConnection)
    ) {
        // Ambient Pastel Mesh Glow spans Viewing Area background
        OneUiAmbientMeshBackground(
            mood = ambientMood,
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .alpha(1f - progress * 0.55f)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            if (overrideTopBar != null) {
                overrideTopBar()
            } else {
                // Restored Samsung One UI Expandable Toolbar (Viewing Area -> 56.dp Collapsed Bar)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(currentHeaderHeight)
                ) {
                    // Expanded Title & Subtitle in Viewing Area
                    if (expandedAlpha > 0.01f) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    start = OneUiDimens.ScreenHorizontalMargin + 4.dp,
                                    end = OneUiDimens.ScreenHorizontalMargin + 4.dp,
                                    bottom = OneUiDimens.AppBarCollapsedHeight
                                )
                                .graphicsLayer {
                                    alpha = expandedAlpha
                                    translationY = -progress * 28f
                                },
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.displayLarge,
                                color = colors.textPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subtitle.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textSecondary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Bottom Action Toolbar Row (always reachable at bottom of header; becomes 56.dp bar when collapsed)
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(OneUiDimens.AppBarCollapsedHeight)
                            .padding(horizontal = OneUiDimens.ScreenHorizontalMargin - 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (toolbarLeading != null) {
                            toolbarLeading()
                            Spacer(modifier = Modifier.width(4.dp))
                        }

                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 6.dp)
                                .graphicsLayer { alpha = collapsedAlpha }
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            content = toolbarActions
                        )
                    }
                }
            }

            if (pinnedTopContent != null) {
                pinnedTopContent()
            }

            // Scrollable Interaction Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                content(Modifier.fillMaxSize())
            }
        }

        // Floating overlays (Floating Search Button, Go-to-Top, Multi-Select Bulk Bar, etc.)
        floatingOverlay()
    }
}

/**
 * Samsung One UI Focus Block:
 * - 26.dp Squircle container, zero heavy shadow.
 * - Supports Type 1 Monotone (default), Type 2 Tinted, or Type 3 Gradation via [gradientBrush].
 */
@Composable
fun OneUiFocusBlock(
    modifier: Modifier = Modifier,
    containerColor: Color = LocalOneUiColors.current.focusBlock,
    gradientBrush: Brush? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = OneUiShapes.FocusBlock
    val baseModifier = modifier
        .fillMaxWidth()
        .clip(shape)
        .then(
            if (gradientBrush != null) {
                Modifier.background(brush = gradientBrush, shape = shape)
            } else {
                Modifier.background(color = containerColor, shape = shape)
            }
        )
        .then(
            if (border != null) Modifier.border(border = border, shape = shape) else Modifier
        )

    Column(
        modifier = baseModifier.padding(contentPadding),
        content = content
    )
}

/**
 * Hairline inset divider used strictly inside a Focus Block.
 */
@Composable
fun OneUiInsetDivider(
    modifier: Modifier = Modifier,
    startInset: Dp = OneUiDimens.InsetDividerHorizontal,
    endInset: Dp = OneUiDimens.InsetDividerHorizontal
) {
    val colors = LocalOneUiColors.current
    HorizontalDivider(
        modifier = modifier.padding(start = startInset, end = endInset),
        thickness = 1.dp,
        color = colors.dividerSubtle
    )
}

/**
 * Subheader placed outside above a Focus Block.
 */
@Composable
fun OneUiSectionSubheader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = LocalOneUiColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = OneUiDimens.ScreenHorizontalMargin + 6.dp,
                end = OneUiDimens.ScreenHorizontalMargin + 6.dp,
                top = 14.dp,
                bottom = 8.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = colors.textSecondary
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * Samsung One UI Icon Button with guaranteed 48x48dp touch target.
 */
@Composable
fun OneUiIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalOneUiColors.current.textPrimary,
    containerColor: Color = Color.Transparent,
    size: Dp = 44.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .oneUiPressable(shape = CircleShape, scaleDown = 0.92f, onClick = onClick)
            .background(containerColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * Samsung One UI 4-dot orbital & breathing loading indicator, faithfully replicating
 * the exact geometry, 983ms cycle, and Bezier easing curves from `loading/ic_process.xml`
 * and `loading/ani_process*.xml`, dynamically colored with the active app theme color.
 */
@Composable
fun OneUiLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    primaryColor: Color = LocalOneUiColors.current.accent,
    secondaryColor: Color = lerp(primaryColor, Color.White, 0.44f),
) {
    val sineInOut70 = remember { CubicBezierEasing(0.33f, 0.0f, 0.30f, 1.0f) }
    val seslCircleInterp1 = remember { CubicBezierEasing(0.34f, 0.0f, 0.31f, 0.97f) }

    val transition = rememberInfiniteTransition(label = "oneUiFourDotLoading")

    // Exact 983ms 0 -> 360 deg continuous rotation (sesl_progress_indeterminate_circle_interpolator2)
    val rotationDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 983, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "oneUiLoadingRotation",
    )

    // Exact 983ms radial breathing: 35 -> 15 (0..500ms, sine_in_out_70) -> 35 (500..983ms, sesl_interp1)
    val orbitUnits by transition.animateFloat(
        initialValue = 35f,
        targetValue = 35f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 983
                35f at 0 using sineInOut70
                15f at 500 using seslCircleInterp1
                35f at 983
            },
            repeatMode = RepeatMode.Restart,
        ),
        label = "oneUiLoadingOrbit",
    )

    Canvas(modifier = modifier.size(size)) {
        val canvasMin = this.size.minDimension
        val scale = canvasMin / 96f
        val dotRadius = 9f * scale // 2.25 * 4 from ic_process.xml
        val orbitPx = orbitUnits * scale
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f

        rotate(degrees = rotationDeg, pivot = Offset(cx, cy)) {
            // dot1 (top: 0, -orbit)
            drawCircle(
                color = primaryColor,
                radius = dotRadius,
                center = Offset(cx, cy - orbitPx),
            )
            // dot2 (left: -orbit, 0)
            drawCircle(
                color = primaryColor,
                radius = dotRadius,
                center = Offset(cx - orbitPx, cy),
            )
            // dot4 (right: +orbit, 0)
            drawCircle(
                color = primaryColor,
                radius = dotRadius,
                center = Offset(cx + orbitPx, cy),
            )
            // dot3 (bottom: 0, +orbit) — complementary lighter shade of theme color
            drawCircle(
                color = secondaryColor,
                radius = dotRadius,
                center = Offset(cx, cy + orbitPx),
            )
        }
    }
}

/**
 * Custom Pull-to-Refresh indicator using [OneUiLoadingIndicator] in a floating One UI circular pill.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OneUiPullToRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalOneUiColors.current
    val fraction = state.distanceFraction.coerceIn(0f, 1.4f)
    val visible = isRefreshing || fraction > 0.04f
    if (!visible) return

    val density = LocalDensity.current
    val maxDropPx = with(density) { 64.dp.toPx() }
    val offsetY = if (isRefreshing) maxDropPx * 0.85f else (fraction.coerceAtMost(1.2f) * maxDropPx)
    val scale = if (isRefreshing) 1f else fraction.coerceIn(0.45f, 1f)
    val alpha = if (isRefreshing) 1f else (fraction * 1.4f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .graphicsLayer {
                translationY = offsetY
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .size(44.dp)
            .shadow(
                elevation = if (colors.isDark) 10.dp else 6.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.22f),
                spotColor = Color.Black.copy(alpha = 0.22f),
            )
            .clip(CircleShape)
            .background(colors.elevated, CircleShape)
            .border(1.dp, colors.hairlineBorder, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (isRefreshing) {
            OneUiLoadingIndicator(size = 26.dp)
        } else {
            // Interactive pull preview: 4 theme-colored dots rotating & contracting smoothly as user pulls
            val primaryColor = colors.accent
            val secondaryColor = lerp(primaryColor, Color.White, 0.44f)
            Canvas(modifier = Modifier.size(26.dp)) {
                val scaleFactor = this.size.minDimension / 96f
                val dotRadius = 9f * scaleFactor
                val orbitPx = (35f - (fraction.coerceIn(0f, 1f) * 14f)) * scaleFactor
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                rotate(degrees = fraction * 220f, pivot = Offset(cx, cy)) {
                    drawCircle(primaryColor, dotRadius, Offset(cx, cy - orbitPx))
                    drawCircle(primaryColor, dotRadius, Offset(cx - orbitPx, cy))
                    drawCircle(primaryColor, dotRadius, Offset(cx + orbitPx, cy))
                    drawCircle(secondaryColor, dotRadius, Offset(cx, cy + orbitPx))
                }
            }
        }
    }
}

/**
 * Clean theme-matched Category Filter Chip (no flashy rainbow colors):
 * - Selected: bright/bold using the active app theme color (colors.accent / colors.onAccent)
 * - Unselected: subtly dimmed neutral pill
 */
@Composable
fun OneUiNeutralChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalOneUiColors.current
    val bgColor = when {
        selected -> colors.accent
        colors.isDark -> Color(0xFF1C1C1F).copy(alpha = 0.72f)
        else -> Color(0xFFECEEF1).copy(alpha = 0.68f)
    }
    val textColor = when {
        selected -> colors.onAccent
        colors.isDark -> colors.textSecondary.copy(alpha = 0.70f)
        else -> colors.textSecondary.copy(alpha = 0.68f)
    }
    val borderColor = when {
        selected -> Color.Transparent
        colors.isDark -> Color.White.copy(alpha = 0.08f)
        else -> Color.Black.copy(alpha = 0.06f)
    }

    Row(
        modifier = modifier
            .height(36.dp)
            .oneUiPressable(shape = OneUiShapes.Pill, scaleDown = 0.96f, onClick = onClick)
            .background(bgColor, OneUiShapes.Pill)
            .border(1.dp, borderColor, OneUiShapes.Pill)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            ),
            color = textColor,
            maxLines = 1
        )
    }
}

/**
 * Samsung One UI Soft Pastel Pill Chip (36.dp height, RoundedCornerShape(50)).
 */
@Composable
fun OneUiPastelChip(
    label: String,
    selected: Boolean,
    pastelTone: OneUiPastelTone = LocalOneUiColors.current.pastelBlue,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    val colors = LocalOneUiColors.current
    val bgColor = if (selected) colors.accent else pastelTone.container
    val textColor = if (selected) colors.onAccent else pastelTone.ink
    val borderColor = if (selected) Color.Transparent else pastelTone.ink.copy(alpha = if (colors.isDark) 0.22f else 0.14f)

    Row(
        modifier = modifier
            .height(36.dp)
            .oneUiPressable(shape = OneUiShapes.Pill, scaleDown = 0.96f, onClick = onClick)
            .background(bgColor, OneUiShapes.Pill)
            .border(1.dp, borderColor, OneUiShapes.Pill)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = textColor,
            maxLines = 1
        )
    }
}

/**
 * Samsung One UI Toggle Switch (48x28dp Pill Track + crisp white Thumb + Haptic Tick).
 */
@Composable
fun OneUiSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = LocalOneUiColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = OneUiMotion.OneUiSheetDpSpring,
        label = "oneUiSwitchThumb"
    )
    val trackColor = if (checked) colors.accent else colors.switchOffTrack

    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .clip(OneUiShapes.Pill)
            .background(trackColor.copy(alpha = if (enabled) 1f else 0.45f))
            .then(
                if (isFocused) Modifier.border(2.dp, Color.White, OneUiShapes.Pill) else Modifier
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.25f))
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(24.dp)
                .shadow(elevation = 2.dp, shape = CircleShape, clip = false)
                .background(Color.White, CircleShape)
        )
    }
}

/**
 * Samsung One UI 7 Thick Pill Slider (Volume / Seek bar style).
 * Height 26.dp full-pill track with embedded leading icon and smooth drag/tap scrubbing.
 */
@Composable
fun OneUiThickPillSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    activeColor: Color = LocalOneUiColors.current.accent,
    trackColor: Color = LocalOneUiColors.current.controlSubtle,
    height: Dp = 28.dp,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val colors = LocalOneUiColors.current
    val coerced = value.coerceIn(0f, 1f)
    var widthPx by remember { mutableFloatStateOf(1f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(OneUiShapes.Pill)
            .background(trackColor)
            .border(1.dp, colors.hairlineBorder, OneUiShapes.Pill)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / widthPx).coerceIn(0f, 1f)
                    onValueChange(fraction)
                    onValueChangeFinished?.invoke()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = { onValueChangeFinished?.invoke() },
                    onDragCancel = { onValueChangeFinished?.invoke() }
                ) { change, _ ->
                    change.consume()
                    val fraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                    onValueChange(fraction)
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Active pill fill
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(coerced.coerceAtLeast(0.08f))
                .clip(OneUiShapes.Pill)
                .background(activeColor)
        )

        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (coerced > 0.14f) Color.White else colors.textSecondary,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .size(16.dp)
            )
        }
    }
}

/**
 * Bottom-reachable Samsung One UI Pill Search Bar (height = 50.dp, RoundedCornerShape(50))
 * with recent/category Pastel Chips and 1-tap clear (×).
 */
@Composable
fun OneUiBottomPillSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String = "Tìm nhạc, video, kênh không quảng cáo...",
    quickChips: List<Pair<String, String>> = emptyList(), // label -> pastelTag
    selectedChip: String? = null,
    onChipClick: (String) -> Unit = {},
    onSearchSubmit: () -> Unit = {},
    isSearching: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    chipsBelowInput: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = LocalOneUiColors.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun dismissKeyboardAndSubmit() {
        focusManager.clearFocus()
        keyboardController?.hide()
        onSearchSubmit()
    }

    @Composable
    fun QuickChipsRow() {
        if (quickChips.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                items(quickChips) { (chipLabel, pastelTag) ->
                    OneUiPastelChip(
                        label = chipLabel,
                        selected = selectedChip == chipLabel,
                        pastelTone = colors.pastelForTag(pastelTag),
                        onClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            onChipClick(chipLabel)
                        }
                    )
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!chipsBelowInput) {
            QuickChipsRow()
        }

        // Luminous Blur Glass Pill Search Input (height = 50.dp)
        var isInputFocused by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(OneUiDimens.SearchBarHeight)
                .shadow(
                    elevation = if (colors.isDark) 8.dp else 4.dp,
                    shape = OneUiShapes.Pill,
                    ambientColor = Color.Black.copy(alpha = 0.14f),
                    spotColor = Color.Black.copy(alpha = 0.14f)
                )
                .clip(OneUiShapes.Pill)
                .background(colors.glassSurface)
                .border(
                    width = if (isInputFocused) 2.5.dp else 1.dp,
                    color = if (isInputFocused) colors.accent else colors.glassBorder,
                    shape = OneUiShapes.Pill
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Tìm kiếm",
                tint = colors.accent,
                modifier = Modifier
                    .size(22.dp)
                    .clickable { dismissKeyboardAndSubmit() }
            )
            Spacer(modifier = Modifier.width(10.dp))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = colors.textPrimary,
                        fontSize = 15.sp
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { dismissKeyboardAndSubmit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .onFocusChanged {
                            isInputFocused = it.isFocused
                            onFocusChanged?.invoke(it.isFocused)
                        }
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.key) {
                                    Key.DirectionDown -> {
                                        focusManager.moveFocus(FocusDirection.Down)
                                        true
                                    }
                                    Key.DirectionUp -> {
                                        focusManager.moveFocus(FocusDirection.Up)
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        }
                )
            }

            if (query.isNotEmpty()) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .oneUiPressable(shape = CircleShape, scaleDown = 0.90f) {
                            onQueryChange("")
                        }
                        .background(colors.controlSubtle, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Xóa từ khóa",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        if (chipsBelowInput) {
            QuickChipsRow()
        }
    }
}

/**
 * Samsung One UI Signature Go-to-Top Floating Button:
 * - Circular 46.dp Luminous Blur button (↑) floating 16.dp above the bottom controls.
 * - Auto-appears when [listState] scrolls past [showAfterIndex] (default item 5).
 * - Auto-fades after 2.8 seconds (2800ms) of scroll inactivity so it never obstructs content.
 * - Tapping smooth-scrolls to top (index 0) and re-expands [appBarState].
 */
@Composable
fun OneUiGoToTopButton(
    listState: LazyListState,
    appBarState: OneUiAppBarState? = null,
    showAfterIndex: Int = 5,
    autoFadeDelayMs: Long = 2800L,
    modifier: Modifier = Modifier
) {
    val colors = LocalOneUiColors.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val isScrolledDeep by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex >= showAfterIndex }
    }

    var visible by remember { mutableStateOf(false) }

    // Trigger visibility whenever scrolled past threshold or scrolling restarts; auto-fade after 2.8s idle
    LaunchedEffect(isScrolledDeep, listState.isScrollInProgress, listState.firstVisibleItemIndex) {
        if (!isScrolledDeep) {
            visible = false
        } else {
            visible = true
            if (!listState.isScrollInProgress) {
                delay(autoFadeDelayMs)
                visible = false
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(220, easing = OneUiMotion.DecelerateEasing)) +
            scaleIn(initialScale = 0.80f, animationSpec = OneUiMotion.OneUiSheetSpring),
        exit = fadeOut(tween(200, easing = OneUiMotion.AccelerateEasing)) +
            scaleOut(targetScale = 0.82f, animationSpec = tween(200))
    ) {
        Box(
            modifier = Modifier
                .size(OneUiDimens.GoToTopSize)
                .shadow(
                    elevation = if (colors.isDark) 10.dp else 6.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.22f),
                    spotColor = Color.Black.copy(alpha = 0.22f)
                )
                .oneUiPressable(shape = CircleShape, scaleDown = 0.90f) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scope.launch {
                        listState.animateScrollToItem(0)
                        appBarState?.expand()
                    }
                }
                .background(colors.glassPopupSurface, CircleShape)
                .border(1.dp, colors.glassBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = "Trở về đầu trang",
                tint = colors.textPrimary,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/**
 * Samsung One UI 7 Live Activity Mini-Player ("Now Bar"):
 * Clean YouTube-style compact bar showing currently playing video/music, Play/Pause, and Next.
 */
@Composable
fun OneUiNowBar(
    title: String,
    artist: String,
    isPlaying: Boolean,
    pastelTag: String = "lavender",
    onExpandSheet: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalOneUiColors.current
    val tone = colors.pastelForTag(pastelTag)

    val pillBrush = Brush.horizontalGradient(
        colors = listOf(
            tone.container.copy(alpha = if (colors.isDark) 0.92f else 0.94f),
            colors.glassPopupSurface
        )
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(OneUiDimens.NowBarHeight)
            .shadow(
                elevation = if (colors.isDark) 12.dp else 8.dp,
                shape = OneUiShapes.Pill,
                ambientColor = Color.Black.copy(alpha = 0.24f),
                spotColor = Color.Black.copy(alpha = 0.24f)
            )
            .pointerInput(Unit) {
                var totalDragY = 0f
                detectVerticalDragGestures(
                    onDragStart = { totalDragY = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        totalDragY += dragAmount
                        if (totalDragY < -32f) {
                            change.consume()
                            onExpandSheet()
                        }
                    }
                )
            }
            .oneUiPressable(shape = OneUiShapes.Pill, scaleDown = 0.985f, onClick = onExpandSheet)
            .background(brush = pillBrush, shape = OneUiShapes.Pill)
            .border(1.dp, colors.glassBorder, OneUiShapes.Pill)
            .padding(start = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(listOf(colors.galaxyAiStart, colors.galaxyAiMid))
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Headphones,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = artist,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Play / Pause button
        Box(
            modifier = Modifier
                .size(38.dp)
                .oneUiPressable(shape = CircleShape, scaleDown = 0.90f, onClick = onTogglePlayPause)
                .background(colors.accent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                tint = colors.onAccent,
                modifier = Modifier.size(21.dp)
            )
        }

        // Next Track button
        OneUiIconButton(
            icon = Icons.Rounded.SkipNext,
            contentDescription = "Bài tiếp theo",
            onClick = onNextTrack,
            tint = colors.textPrimary,
            size = 38.dp
        )
    }
}

/**
 * Samsung One UI 7 Floating Pill Bottom Navigation Bar:
 * - 4 tabs (Khám phá, Nhạc nền, Thư viện, Tài khoản).
 * - No horizontal swipe between tabs (strict One UI ergonomics).
 * - Tapping the currently active tab invokes [onTabReselected] (smooth scroll to top + re-expand App Bar).
 */
@Composable
fun OneUiFloatingPillBottomNav(
    selectedTab: OneUiNavTab,
    onTabSelected: (OneUiNavTab) -> Unit,
    onTabReselected: (OneUiNavTab) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusStateChanged: ((Boolean) -> Unit)? = null
) {
    val colors = LocalOneUiColors.current
    val haptic = LocalHapticFeedback.current

    Row(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .fillMaxWidth()
            .height(OneUiDimens.FloatingNavHeight)
            .shadow(
                elevation = if (colors.isDark) 14.dp else 8.dp,
                shape = OneUiShapes.Pill,
                ambientColor = Color.Black.copy(alpha = 0.22f),
                spotColor = Color.Black.copy(alpha = 0.18f)
            )
            .clip(OneUiShapes.Pill)
            .background(colors.glassSurface)
            .border(1.dp, colors.glassBorder, OneUiShapes.Pill)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .focusGroup()
            .onFocusChanged { onFocusStateChanged?.invoke(it.hasFocus) },
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        OneUiNavTab.entries.forEach { tab ->
            val isSelected = tab == selectedTab
            val interactionSource = remember { MutableInteractionSource() }
            val isFocused by interactionSource.collectIsFocusedAsState()
            val iconScale by animateFloatAsState(
                targetValue = if (isSelected || isFocused) 1.08f else 1.0f,
                animationSpec = OneUiMotion.OneUiPressSpring,
                label = "navTabScale_${tab.name}"
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(
                        if (isSelected && focusRequester != null) {
                            Modifier.focusRequester(focusRequester)
                        } else {
                            Modifier
                        }
                    )
                    .clip(OneUiShapes.Pill)
                    .background(
                        when {
                            isFocused -> colors.accent.copy(alpha = 0.28f)
                            isSelected -> colors.accentSoft
                            else -> Color.Transparent
                        },
                        OneUiShapes.Pill
                    )
                    .then(
                        if (isFocused) {
                            Modifier.border(2.5.dp, colors.accent, OneUiShapes.Pill)
                        } else {
                            Modifier
                        }
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = colors.accent.copy(alpha = 0.16f))
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (isSelected) {
                            onTabReselected(tab)
                        } else {
                            onTabSelected(tab)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (isSelected || isFocused) tab.filledIcon else tab.outlinedIcon,
                        contentDescription = tab.label,
                        tint = if (isSelected || isFocused) colors.accent else colors.textSecondary,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            }
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isSelected || isFocused) colors.accent else colors.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Samsung One UI Bottom-Anchored Dialog:
 * - Pushed ergonomically to the bottom of the screen (16.dp bottom margin, 14.dp side margin).
 * - 28.dp rounded corners on all 4 sides.
 * - Horizontal action button row with a 1.dp vertical hairline divider between actions.
 */
@Composable
fun OneUiBottomAnchoredDialog(
    title: String,
    onDismissRequest: () -> Unit,
    dismissText: String = "Hủy",
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmDestructive: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalOneUiColors.current

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.scrimOverlay)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissRequest
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = 16.dp)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {} // absorb clicks inside dialog
                    ),
                shape = OneUiShapes.Dialog,
                color = colors.elevated,
                border = BorderStroke(1.dp, colors.hairlineBorder),
                shadowElevation = 18.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 22.dp, bottom = 12.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                        color = colors.textPrimary,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        content = content
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    // Action Row with One UI vertical hairline divider
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .heightIn(min = OneUiDimens.MinTouchTarget),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = OneUiDimens.MinTouchTarget)
                                .oneUiPressable(shape = OneUiShapes.Pill, onClick = onDismissRequest),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = dismissText,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textSecondary
                            )
                        }

                        if (confirmText != null && onConfirm != null) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(18.dp)
                                    .background(colors.dividerSubtle)
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = OneUiDimens.MinTouchTarget)
                                    .oneUiPressable(shape = OneUiShapes.Pill, onClick = onConfirm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = confirmText,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (confirmDestructive) colors.destructive else colors.accent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Animated Multi-Select Bottom Action Bar (Luminous Blur glass bar replacing Bottom Nav).
 */
@Composable
fun OneUiMultiSelectActionBar(
    visible: Boolean,
    actions: List<Triple<String, ImageVector, () -> Unit>>,
    modifier: Modifier = Modifier
) {
    val colors = LocalOneUiColors.current

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(220)),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(180))
    ) {
        Row(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .fillMaxWidth()
                .height(66.dp)
                .shadow(14.dp, OneUiShapes.FocusBlock)
                .clip(OneUiShapes.FocusBlock)
                .background(colors.glassPopupSurface)
                .border(1.dp, colors.glassBorder, OneUiShapes.FocusBlock)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            actions.forEach { (label, icon, onClick) ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .oneUiPressable(shape = OneUiShapes.Control, scaleDown = 0.94f, onClick = onClick),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (label == "Xóa") colors.destructive else colors.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (label == "Xóa") colors.destructive else colors.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Samsung One UI Pill Snackbar for non-intrusive feedback (e.g., Undo, Cookie Saved, Audio-Only ON).
 */
@Composable
fun OneUiPillSnackbar(
    message: String?,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalOneUiColors.current
    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(220)),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(180))
    ) {
        if (message != null) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .shadow(10.dp, OneUiShapes.Pill)
                    .clip(OneUiShapes.Pill)
                    .background(if (colors.isDark) Color(0xEB2A2A2F) else Color(0xEB1D1E22))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), OneUiShapes.Pill)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                    color = Color.White,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (actionLabel != null && onAction != null) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF6BB5FF),
                        modifier = Modifier.clickable(onClick = onAction)
                    )
                }
            }
        }
    }
}
