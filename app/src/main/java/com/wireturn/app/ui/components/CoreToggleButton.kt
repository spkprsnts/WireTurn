@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.CoreServiceState
import com.wireturn.app.R
import com.wireturn.app.XrayServiceState
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.VerticalAnimatedText
import com.wireturn.app.ui.theme.ContentAlpha
import com.wireturn.app.viewmodel.CoreState
import com.wireturn.app.viewmodel.MainViewModel
import com.wireturn.app.viewmodel.XrayState
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun CoreToggleButton(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    size: Dp = 160.dp,
    shape: Shape? = null,
    isFloat: Boolean = false,
    isVisible: Boolean = true,
    statusAlignment: Alignment.Horizontal = Alignment.End,
    onClick: () -> Unit
) {
    val coreState by viewModel.coreState.collectAsStateWithLifecycle()
    val xrayState by XrayServiceState.state.collectAsStateWithLifecycle()
    val xrayConfig by viewModel.xrayConfig.collectAsStateWithLifecycle()
    val autoLaunchSettings by viewModel.autoLaunchSettings.collectAsStateWithLifecycle()

    val restartAttempt by CoreServiceState.restartAttempt.collectAsStateWithLifecycle()
    val isRestarting = restartAttempt != null

    var wasActiveBeforeRestart by remember { mutableStateOf(false) }

    val isXrayWorking = xrayState == XrayState.Running || xrayState == XrayState.DirectRoute
    val isCoreActuallyConnected =
        coreState is CoreState.Connected || (coreState is CoreState.Suppressed && isXrayWorking)
    val actuallyRestarting = isRestarting || (wasActiveBeforeRestart && isCoreActuallyConnected)

    val toggleState = remember(coreState, xrayState, actuallyRestarting, xrayConfig.enabled) {
        when {
            actuallyRestarting -> "loading"
            coreState is CoreState.Starting ||
                    coreState is CoreState.Stopping ||
                    coreState is CoreState.Connecting ||
                    coreState is CoreState.CaptchaRequired ||
                    coreState is CoreState.WaitingForNetwork ||
                    (coreState is CoreState.Suppressed && !isXrayWorking) -> "loading"

            coreState is CoreState.Error -> "error"

            (xrayConfig.enabled && !isXrayWorking && coreState !is CoreState.Idle) -> "loading"

            isCoreActuallyConnected -> "active"
            else -> "idle"
        }
    }

    LaunchedEffect(isRestarting, isCoreActuallyConnected) {
        if (isRestarting) {
            if (isCoreActuallyConnected || coreState is CoreState.Starting || coreState is CoreState.Connecting) {
                wasActiveBeforeRestart = true
            }
        } else if (wasActiveBeforeRestart) {
            if (!isCoreActuallyConnected) {
                wasActiveBeforeRestart = false
            } else {
                // Если мы все еще в состоянии Connected после завершения флага перезапуска,
                // ждем реального изменения состояния или сбрасываем по таймауту,
                // чтобы "Перезапуск" не висел вечно.
                delay(1000.milliseconds)
                wasActiveBeforeRestart = false
            }
        }
    }

    val context = LocalContext.current
    var isInitialComposition by remember { mutableStateOf(true) }
    LaunchedEffect(toggleState) {
        if (isInitialComposition) {
            isInitialComposition = false
            return@LaunchedEffect
        }
        when (toggleState) {
            "active" -> HapticUtil.perform(context, HapticUtil.Pattern.SUCCESS)
            "error" -> HapticUtil.perform(context, HapticUtil.Pattern.ERROR)
        }
    }

    val statusText = when {
        actuallyRestarting -> restartAttempt?.let {
            val max = it.max
            if (max != null) stringResource(R.string.notification_restart, it.attempt, max)
            else stringResource(R.string.notification_restart_eternal, it.attempt)
        }
            ?: stringResource(R.string.core_restarting)

        coreState is CoreState.Connected -> {
            if (xrayState == XrayState.DirectRoute) stringResource(R.string.direct_route_active)
            else stringResource(R.string.core_active)
        }

        coreState is CoreState.Starting -> stringResource(R.string.starting)
        coreState is CoreState.Stopping -> stringResource(R.string.stopping)
        coreState is CoreState.Connecting -> stringResource(R.string.connecting)
        coreState is CoreState.Suppressed -> {
            if (xrayState == XrayState.DirectRoute) stringResource(R.string.direct_route_active)
            else stringResource(R.string.connecting)
        }

        coreState is CoreState.CaptchaRequired -> stringResource(R.string.core_captcha_required)
        coreState is CoreState.WaitingForNetwork -> stringResource(R.string.status_waiting_for_network)
        coreState is CoreState.Error -> (coreState as CoreState.Error).message
        else -> if (autoLaunchSettings.enabled) stringResource(R.string.core_auto_launch_active) else stringResource(
            R.string.core_press_to_start
        )
    }

    val statusColor by animateColorAsState(
        targetValue = when (toggleState) {
            "active" -> MaterialTheme.colorScheme.primary
            "loading" -> MaterialTheme.colorScheme.tertiary
            "error" -> MaterialTheme.colorScheme.error
            else -> if (autoLaunchSettings.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(
                alpha = ContentAlpha.secondary
            )
        },
        label = "status_color"
    )

    // Loading either way; only the shapes it spins through tell turning off from coming up
    val turningOff = !actuallyRestarting && (coreState as? CoreState.Stopping)?.turningOff == true

    var showTooltip by remember { mutableStateOf(false) }
    var previousToggleState by remember { mutableStateOf<String?>(null) }
    var lastActiveStatusText by remember { mutableStateOf(statusText) }

    LaunchedEffect(statusText) {
        if (toggleState != "idle") {
            lastActiveStatusText = statusText
        }
    }

    LaunchedEffect(toggleState, statusText, isVisible) {
        if (!isVisible || toggleState == "idle") {
            showTooltip = false
            previousToggleState = toggleState
            return@LaunchedEffect
        }

        if (isFloat && previousToggleState != null && (previousToggleState != toggleState || lastActiveStatusText != statusText)) {
            showTooltip = true
        }
        previousToggleState = toggleState

        if (showTooltip) {
            delay(5000.milliseconds)
            showTooltip = false
        }
    }

    if (isFloat) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom,
            modifier = modifier
                .width(size)
                .graphicsLayer(clip = false)
        ) {
            val targetBias = if (statusAlignment == Alignment.Start) -1f else 1f
            val animatedBias by animateFloatAsState(
                targetBias,
                spring(stiffness = Spring.StiffnessLow)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentSize(unbounded = true, align = BiasAlignment(animatedBias, 0f))
                    .graphicsLayer(clip = false)
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showTooltip && isVisible,
                    enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                    exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape,
                        modifier = Modifier
                            .padding(bottom = 8.dp)
                            .shadow(4.dp, CircleShape),
                        tonalElevation = 8.dp
                    ) {
                        VerticalAnimatedText(
                            text = if (showTooltip) statusText else lastActiveStatusText,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = statusColor,
                            maxLines = 1
                        )
                    }
                }
            }

            CoreToggleButtonInternal(
                toggleState = toggleState,
                xrayState = xrayState,
                turningOff = turningOff,
                isLocked = autoLaunchSettings.enabled,
                size = size,
                shape = shape,
                onClick = onClick
            )
        }
    } else {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = modifier
        ) {
            CoreToggleButtonInternal(
                toggleState = toggleState,
                xrayState = xrayState,
                turningOff = turningOff,
                isLocked = autoLaunchSettings.enabled,
                size = size,
                shape = shape,
                onClick = onClick
            )

            VerticalAnimatedText(
                text = statusText,
                style = MaterialTheme.typography.titleMedium,
                color = statusColor,
                textAlign = TextAlign.Center,
                contentAlignment = Alignment.Center
            )
        }
    }
}

/** One full turn of the button shape while connecting */
private const val LOADING_TURN_MS = 5000

/** How long each shape holds while connecting before morphing into the next */
private const val LOADING_SHAPE_MS = 1300L

/**
 * Shapes cycled while connecting, after M3E's loading indicator. The sun is left out, it marks
 * a connection
 */
private val LOADING_POLYGONS by lazy {
    listOf(
        MaterialShapes.SoftBurst,
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Pentagon,
        MaterialShapes.Pill,
        MaterialShapes.Cookie4Sided,
        MaterialShapes.Oval
    )
}

/**
 * Shapes cycled while the tunnel is being turned off (not a stop on the way to a restart, which
 * reads as loading): rounder, lobed ones none of the other states use, turning the other way -
 * winding down rather than connecting
 */
private val STOPPING_POLYGONS by lazy {
    listOf(
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Cookie12Sided,
        MaterialShapes.Flower,
        MaterialShapes.Cookie6Sided,
        MaterialShapes.Clover8Leaf
    )
}

/** The least a shape turns on a morph before it comes to rest */
private const val MIN_MORPH_TURN = 60f

/** A morph frame's outline with the center its shapes turn about and its farthest reach from it */
private class MorphShape(
    val path: android.graphics.Path,
    val centerX: Float,
    val centerY: Float,
    val radius: Float
) {
    companion object {
        fun of(morph: Morph, progress: Float): MorphShape {
            val path = android.graphics.Path()
            // Points along the curves, not their control points, which reach past them
            val xs = ArrayList<Float>()
            val ys = ArrayList<Float>()
            var first = true
            morph.forEachCubic(progress) { c ->
                if (first) {
                    path.moveTo(c.anchor0X, c.anchor0Y)
                    first = false
                }
                path.cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
                for (i in 0 until CURVE_SAMPLES) {
                    val t = i.toFloat() / CURVE_SAMPLES
                    val u = 1 - t
                    val a = u * u * u
                    val b = 3 * u * u * t
                    val d = 3 * u * t * t
                    val e = t * t * t
                    xs += a * c.anchor0X + b * c.control0X + d * c.control1X + e * c.anchor1X
                    ys += a * c.anchor0Y + b * c.control0Y + d * c.control1Y + e * c.anchor1Y
                }
            }
            path.close()

            // The area's centroid, not RoundedPolygon.center: MaterialShapes declare (0.5, 0.5)
            // for shapes whose middle sits elsewhere, like the pentagon. A shape turned about its
            // centroid by its symmetry step lands on itself
            var area2 = 0f
            var sumX = 0f
            var sumY = 0f
            for (i in xs.indices) {
                val j = (i + 1) % xs.size
                val cross = xs[i] * ys[j] - xs[j] * ys[i]
                area2 += cross
                sumX += (xs[i] + xs[j]) * cross
                sumY += (ys[i] + ys[j]) * cross
            }
            val cx = if (area2 != 0f) sumX / (3 * area2) else 0.5f
            val cy = if (area2 != 0f) sumY / (3 * area2) else 0.5f

            var maxDistSq = 0f
            for (i in xs.indices) {
                val dx = xs[i] - cx
                val dy = ys[i] - cy
                maxDistSq = maxOf(maxDistSq, dx * dx + dy * dy)
            }
            return MorphShape(path, cx, cy, sqrt(maxDistSq).coerceAtLeast(1e-3f))
        }

        private const val CURVE_SAMPLES = 8
    }
}

/** The button at rest, or spinning through shapes */
private sealed interface ButtonShape {
    /** A shape and the turn mapping it onto itself */
    data class Rest(val polygon: RoundedPolygon, val restStep: Float) : ButtonShape

    /** The shapes it morphs through, and which way it turns: 1 clockwise, -1 not */
    data class Spin(val cycle: List<RoundedPolygon>, val sign: Float) : ButtonShape
}

@Composable
private fun CoreToggleButtonInternal(
    toggleState: String,
    xrayState: XrayState,
    turningOff: Boolean,
    modifier: Modifier = Modifier,
    isLocked: Boolean = false,
    size: Dp = 160.dp,
    shape: Shape? = null,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val target = remember(toggleState, xrayState, turningOff) {
        when (toggleState) {
            "active" -> ButtonShape.Rest(
                if (xrayState == XrayState.DirectRoute) MaterialShapes.VerySunny else MaterialShapes.Sunny,
                restStep = 45f
            )
            "loading" -> if (turningOff) ButtonShape.Spin(STOPPING_POLYGONS, sign = -1f)
            else ButtonShape.Spin(LOADING_POLYGONS, sign = 1f)
            "error" -> ButtonShape.Rest(MaterialShapes.Triangle, restStep = 120f)
            else -> ButtonShape.Rest(MaterialShapes.Cookie7Sided, restStep = 360f / 7)
        }
    }
    // Each cycle starts at a random shape. Keyed remembers reset in the same composition the
    // state changes, so the morph never heads for a stale shape first
    val cycle = (target as? ButtonShape.Spin)?.cycle
    val cycleStart = remember(cycle) { cycle?.let { Random.nextInt(it.size) } ?: 0 }
    var cycleStep by remember(cycle) { mutableIntStateOf(0) }
    LaunchedEffect(cycle) {
        while (cycle != null) {
            delay(LOADING_SHAPE_MS)
            cycleStep++
        }
    }
    val targetPolygon = when (target) {
        is ButtonShape.Spin -> target.cycle[(cycleStart + cycleStep) % target.cycle.size]
        is ButtonShape.Rest -> target.polygon
    }

    // The shape turns along with every morph and keeps turning while connecting. Off a spin it
    // carries its speed into a spring that stops on a turn mapping the new shape onto itself, so
    // at rest every shape sits as drawn
    val rotation = remember { Animatable(0f) }
    // Which way it last spun: coming to rest it carries on that way rather than swinging back
    var spinSign by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(target) {
        when (target) {
            is ButtonShape.Spin -> {
                spinSign = target.sign
                while (true) {
                    rotation.animateTo(
                        rotation.value + 360f * spinSign,
                        tween(LOADING_TURN_MS, easing = LinearEasing)
                    )
                }
            }

            is ButtonShape.Rest -> {
                val restAngle = if (spinSign > 0) {
                    ceil((rotation.value + MIN_MORPH_TURN) / target.restStep) * target.restStep
                } else {
                    floor((rotation.value - MIN_MORPH_TURN) / target.restStep) * target.restStep
                }
                rotation.animateTo(
                    restAngle,
                    spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow)
                )
                rotation.snapTo(rotation.value.mod(360f))
            }
        }
    }

    var startPolygon by remember { mutableStateOf(targetPolygon) }
    var endPolygon by remember { mutableStateOf(targetPolygon) }
    val morphAnim = remember { Animatable(1f) }
    LaunchedEffect(targetPolygon) {
        startPolygon = endPolygon
        endPolygon = targetPolygon
        morphAnim.snapTo(0f)
        morphAnim.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessLow
            )
        )
    }
    val morph = remember(startPolygon, endPolygon) { Morph(startPolygon, endPolygon) }
    val morphProgress = morphAnim.value.coerceIn(0f, 1f)

    val morphShape = remember(morph, morphProgress) { MorphShape.of(morph, morphProgress) }
    val rotationDegrees = rotation.value
    val animatedShape: Shape = shape ?: remember(morphShape, rotationDegrees) {
        object : Shape {
            override fun createOutline(
                size: Size,
                layoutDirection: LayoutDirection,
                density: Density
            ): Outline {
                // The shape's own center goes to the middle of the button and the farthest point
                // of its outline to the edge: fitting the bounding box instead put lopsided shapes
                // like the triangle off center, and turning them about the box's middle swung them
                // further off
                val scale = minOf(size.width, size.height) / 2 / morphShape.radius
                val matrix = android.graphics.Matrix().apply {
                    setTranslate(-morphShape.centerX, -morphShape.centerY)
                    postScale(scale, scale)
                    postRotate(rotationDegrees)
                    postTranslate(size.width / 2, size.height / 2)
                }
                val path = android.graphics.Path(morphShape.path)
                path.transform(matrix)
                return Outline.Generic(path.asComposePath())
            }
        }
    }

    val containerColor by animateColorAsState(
        targetValue = when (toggleState) {
            "active" -> if (xrayState == XrayState.DirectRoute) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
            "loading" -> MaterialTheme.colorScheme.tertiary
            "error" -> MaterialTheme.colorScheme.errorContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "btn_bg"
    )

    val contentColor by animateColorAsState(
        targetValue = when (toggleState) {
            "active" -> if (xrayState == XrayState.DirectRoute) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
            "loading" -> MaterialTheme.colorScheme.onTertiary
            "error" -> MaterialTheme.colorScheme.onErrorContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "btn_fg"
    )

    val scale = remember { Animatable(1f) }
    LaunchedEffect(isPressed) {
        scale.animateTo(
            targetValue = if (isPressed) 0.9f else 1f,
            animationSpec = if (isPressed) {
                spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioNoBouncy)
            } else {
                spring(
                    stiffness = Spring.StiffnessMediumLow,
                    dampingRatio = Spring.DampingRatioLowBouncy
                )
            }
        )
    }

    Box(contentAlignment = Alignment.Center, modifier = modifier.size(size)) {
        val surfaceSize = size * (148f / 160f)
        val iconSize = size * (66f / 160f)
        val spinnerSize = size * (54f / 160f)
        val lockOffset = size * (12f / 160f)
        val lockSize = (size * (36f / 160f)).coerceAtLeast(20.dp)
        val lockIconSize = (size * (18f / 160f)).coerceAtLeast(12.dp)

        val elevation by animateDpAsState(
            targetValue = when {
                isPressed -> 0.dp
                toggleState == "loading" -> 4.dp
                toggleState == "active" || toggleState == "error" -> 12.dp
                else -> 22.dp
            } * (size / 160.dp),
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessLow
            ),
            label = "elevation"
        )

        Surface(
            onClick = onClick,
            interactionSource = interactionSource,
            modifier = Modifier
                .size(surfaceSize)
                // Read in the draw phase: .scale(scale.value) read it during composition and
                // recomposed the button on every frame of the press animation.
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(animatedShape),
            shape = animatedShape,
            color = containerColor,
            shadowElevation = 0.dp,
            tonalElevation = elevation.coerceAtMost(16.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val iconKey =
                        if (toggleState == "active" && xrayState == XrayState.DirectRoute) "direct" else toggleState
                    val iconSpatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                    val iconEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = iconKey,
                        transitionSpec = {
                            (fadeIn(iconEffectsSpec) + scaleIn(iconSpatialSpec, initialScale = 0.5f)) togetherWith
                                (fadeOut(iconEffectsSpec) + scaleOut(iconSpatialSpec, targetScale = 0.5f))
                        },
                        contentAlignment = Alignment.Center,
                        label = "btn_icon"
                    ) { key ->
                        when (key) {
                            "loading" -> CircularWavyProgressIndicator(
                                modifier = Modifier.size(spinnerSize),
                                color = contentColor
                            )

                            "active" -> Icon(
                                painterResource(R.drawable.check_24px),
                                stringResource(R.string.core_active_stop),
                                Modifier.size(iconSize),
                                tint = contentColor
                            )

                            "direct" -> Icon(
                                painterResource(R.drawable.ethernet_24px),
                                stringResource(R.string.direct_route_active_stop),
                                Modifier.size(iconSize),
                                tint = contentColor
                            )

                            "error" -> Icon(
                                painterResource(R.drawable.error_24px),
                                stringResource(R.string.core_error_restart),
                                Modifier.size(iconSize),
                                tint = contentColor
                            )

                            else -> Icon(
                                painterResource(R.drawable.power_24px),
                                stringResource(R.string.start_core),
                                Modifier.size(iconSize),
                                tint = contentColor
                            )
                        }
                    }
                }
            }
        }

        if (isLocked) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = -lockOffset, y = lockOffset)
                    .size(lockSize)
                    .shadow(
                        elevation = (3.dp * (size / 160.dp)).coerceAtLeast(1.dp),
                        shape = CircleShape
                    ),
                tonalElevation = (3.dp * (size / 160.dp)).coerceAtLeast(1.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.lock_24px),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(lockIconSize)
                    )
                }
            }
        }
    }
}
