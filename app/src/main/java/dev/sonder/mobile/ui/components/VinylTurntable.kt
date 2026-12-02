package dev.sonder.mobile.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import dev.sonder.mobile.ui.theme.SonderMotion
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import coil3.compose.AsyncImage
import dev.sonder.mobile.R
import dev.sonder.mobile.ui.screens.formatDuration
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import android.graphics.Bitmap as AndroidBitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.ui.graphics.Path as ComposePath

/**
 * Zone edges as fractions of the record radius; matches Sonder Desktop's `vinylSurface.ts`.
 */
object VinylZones {
    const val LABEL = 0.44f
    const val RUN_OUT = 0.51f
    const val PROGRAMME_IN = 0.52f
    const val PROGRAMME_OUT = 0.915f
    const val LEAD_IN_OUT = 0.955f
    const val LIP_IN = 0.962f
    const val RING_R_FRACTION = (220f + 255f) / 2f / 500f // 0.475f of record radius
    const val LIGHT_AXIS_RAD = -0.42
}

/**
 * Desktop 1000-unit turntable stage geometry (`app/src/lib/turntable.ts`).
 */
object TurntableGeometry {
    const val STAGE = 1000f
    val RECORD_CENTER = Offset(450f, 500f)
    const val RECORD_RADIUS = 430f
    const val PLATTER_RADIUS = 445.5f
    const val LABEL_FRACTION = 0.44f
    val PIVOT = Offset(900f, 140f)
    const val REACH = 520f
    const val START_FRACTION = 0.93f
    const val END_FRACTION = LABEL_FRACTION + 0.07f // 0.51f
    const val REST_ANGLE = 84f

    private val dx = RECORD_CENTER.x - PIVOT.x
    private val dy = RECORD_CENTER.y - PIVOT.y
    private val D = hypot(dx, dy)
    private val TOWARD_CENTER = toDeg(atan2(dy, dx))

    val START_ANGLE: Float = angleForRadius(START_FRACTION * RECORD_RADIUS)
    val END_ANGLE: Float = angleForRadius(END_FRACTION * RECORD_RADIUS)

    fun angleForRadius(radius: Float): Float {
        val cosVal = ((REACH * REACH + D * D - radius * radius) / (2f * REACH * D)).coerceIn(-1f, 1f)
        return TOWARD_CENTER - toDeg(acos(cosVal))
    }

    fun radiusForAngle(angle: Float): Float {
        val turn = toRad(TOWARD_CENTER - angle)
        return sqrt(max(0f, REACH * REACH + D * D - 2f * REACH * D * cos(turn)))
    }

    fun armAngleFor(fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        val r = (START_FRACTION + (END_FRACTION - START_FRACTION) * f) * RECORD_RADIUS
        return angleForRadius(r)
    }

    fun fractionForAngle(angle: Float): Float {
        if (angle <= START_ANGLE) return 0f
        if (angle >= END_ANGLE) return 1f
        val f = (radiusForAngle(angle) / RECORD_RADIUS - START_FRACTION) / (END_FRACTION - START_FRACTION)
        return f.coerceIn(0f, 1f)
    }

    fun stylusAt(angle: Float): Offset {
        val a = toRad(angle)
        return Offset(PIVOT.x + REACH * cos(a), PIVOT.y + REACH * sin(a))
    }

    fun angleAroundPivot(point: Offset): Float =
        toDeg(atan2(point.y - PIVOT.y, point.x - PIVOT.x))

    private fun toDeg(rad: Float): Float = (rad * 180f / PI.toFloat())
    private fun toRad(deg: Float): Float = (deg * PI.toFloat() / 180f)
}

/**
 * Critically/underdamped fixed-step spring integrator matching `app/src/lib/motion.ts`.
 */
internal class DesktopSpring(
    initialValue: Float,
    var stiffness: Float,
    var damping: Float,
) {
    var value: Float = initialValue
    var velocity: Float = 0f
    var target: Float = initialValue
    private var carry: Float = 0f

    val settled: Boolean
        get() = abs(target - value) < REST && abs(velocity) < REST

    fun snap(v: Float) {
        value = v
        target = v
        velocity = 0f
        carry = 0f
    }

    fun step(dt: Float): Boolean {
        if (settled) {
            value = target
            velocity = 0f
            return false
        }
        val k = stiffness
        val c = 2f * damping * sqrt(k)
        carry += dt
        while (carry >= STEP) {
            carry -= STEP
            val accel = k * (target - value) - c * velocity
            velocity += accel * STEP
            value += velocity * STEP
        }
        return true
    }

    companion object {
        private const val STEP = 1f / 120f
        private const val REST = 1e-3f
    }
}

private const val SPIN_SPEED_DEG_PER_SEC = 26f
private const val SPIN_UP_STIFFNESS = 64f
private const val SPIN_DOWN_STIFFNESS = 12f
private const val JUMP_DEGREES = 1.5f
private const val SEEK_HOLD_NANOS = 1_500_000_000L

/**
 * Tactile vinyl turntable (`TurntableStage` + `VinylDisc` + hydraulic `Tonearm`) matching Sonder
 * Desktop's 1000-unit stage geometry, anisotropic vinyl sheen, circular dead-wax title ring,
 * machined aluminum platter, and drag-to-seek tonearm. Respects Android reduced motion.
 */
@Composable
fun VinylTurntable(
    artUrl: String?,
    isPlaying: Boolean,
    progress: Float,
    showVinyl: Boolean,
    modifier: Modifier = Modifier,
    artModifier: Modifier = Modifier,
    isHiRes: Boolean = false,
    albumTitle: String = "",
    durationMs: Long = 0L,
    onSeekFraction: ((Float) -> Unit)? = null,
) {
    val reduced = rememberReducedMotion()
    val turntableDesc = stringResource(R.string.turntable_description, albumTitle.ifBlank { "Sonder" })
    val seekHintDesc = stringResource(R.string.turntable_seek_hint)

    AnimatedContent(
        targetState = showVinyl,
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            if (reduced) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val springSpec = spring<Float>(
                    dampingRatio = SonderMotion.MorphSpatialDamping,
                    stiffness = SonderMotion.MorphSpatialStiffness,
                )
                (fadeIn(springSpec) + scaleIn(initialScale = 0.92f, animationSpec = springSpec)) togetherWith
                    (fadeOut(springSpec) + scaleOut(targetScale = 0.94f, animationSpec = springSpec))
            } using SizeTransform(clip = false)
        },
        label = "vinylCoverMorph",
    ) { vinylMode ->
        if (!vinylMode) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                val coverSide = minOf(maxWidth, maxHeight) * 0.84f
                Box(
                    modifier = Modifier
                        .size(coverSide)
                        .then(artModifier)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (artUrl != null) {
                        AsyncImage(
                            model = artUrl,
                            contentDescription = albumTitle.ifBlank { null },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                if (isHiRes) {
                    HiResAudioBadge(
                        height = 30.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                    )
                }
            }
            return@AnimatedContent
        }

    val context = LocalContext.current
    val density = LocalDensity.current
    val labelTypeface = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.momo_trust_sans_regular) }.getOrNull()
            ?: Typeface.SANS_SERIF
    }

    var discAngleDeg by remember { mutableFloatStateOf(0f) }
    val spinVelocity = remember { DesktopSpring(0f, SPIN_UP_STIFFNESS, 1f) }

    // Smooth Desktop spin-up (64) / coast-down (12) angular velocity inertia at 26 deg/s.
    LaunchedEffect(isPlaying, reduced) {
        if (reduced) {
            spinVelocity.snap(0f)
            discAngleDeg = 0f
            return@LaunchedEffect
        }
        spinVelocity.target = if (isPlaying) SPIN_SPEED_DEG_PER_SEC else 0f
        var lastNanos = 0L
        while (true) {
            var stillMoving = false
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    spinVelocity.stiffness =
                        if (spinVelocity.target > spinVelocity.value) SPIN_UP_STIFFNESS else SPIN_DOWN_STIFFNESS
                    val moving = spinVelocity.step(dt)
                    val v = max(0f, spinVelocity.value)
                    if (v > 0f) {
                        discAngleDeg = (discAngleDeg + v * dt) % 360f
                    }
                    stillMoving = moving || v > 0f
                } else {
                    stillMoving = true
                }
                lastNanos = now
            }
            if (!stillMoving && !isPlaying) break
        }
    }

    val latestProgress by rememberUpdatedState(progress.coerceIn(0f, 1f))
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestOnSeek by rememberUpdatedState(onSeekFraction)

    var dragging by remember { mutableStateOf(false) }
    var dragAngle by remember { mutableFloatStateOf(TurntableGeometry.START_ANGLE) }
    var dragStartAngle by remember { mutableFloatStateOf(TurntableGeometry.START_ANGLE) }
    var pendingSeekTarget by remember { mutableStateOf<Float?>(null) }
    var pendingSeekUntilNanos by remember { mutableLongStateOf(0L) }
    var lowerDelayVersion by remember { mutableIntStateOf(0) }

    val angleSpring = remember { DesktopSpring(TurntableGeometry.REST_ANGLE, 70f, 0.82f) }
    val liftSpring = remember { DesktopSpring(0f, 180f, 0.95f) }
    var renderedArmAngle by remember { mutableFloatStateOf(TurntableGeometry.REST_ANGLE) }
    var renderedArmLift by remember { mutableFloatStateOf(0f) }

    val canSeek = latestOnSeek != null && durationMs > 0L

    // Tonearm spring loop (angle + cueing lift).
    LaunchedEffect(reduced, canSeek) {
        if (reduced) {
            val target = if (latestIsPlaying || latestProgress > 0f) {
                TurntableGeometry.armAngleFor(latestProgress)
            } else {
                TurntableGeometry.REST_ANGLE
            }
            angleSpring.snap(target)
            liftSpring.snap(0f)
            renderedArmAngle = target
            renderedArmLift = 0f
        }
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val pendingTarget = pendingSeekTarget
                    val waitingForSeek = pendingTarget != null &&
                        now <= pendingSeekUntilNanos &&
                        abs(latestProgress - pendingTarget) > 0.03f
                    if (pendingTarget != null && !waitingForSeek) {
                        pendingSeekTarget = null
                    }

                    if (!dragging && !waitingForSeek) {
                        val target = if (latestIsPlaying || latestProgress > 0f) {
                            TurntableGeometry.armAngleFor(latestProgress)
                        } else {
                            TurntableGeometry.REST_ANGLE
                        }
                        if (reduced) {
                            angleSpring.snap(target)
                            liftSpring.snap(0f)
                        } else {
                            if (angleSpring.settled && abs(target - angleSpring.value) <= JUMP_DEGREES) {
                                angleSpring.snap(target)
                            } else {
                                angleSpring.target = target
                            }
                            liftSpring.target = if (abs(angleSpring.target - angleSpring.value) > JUMP_DEGREES) 0.5f else 0f
                        }
                    }

                    liftSpring.stiffness = if (liftSpring.target > liftSpring.value) 180f else 42f
                    liftSpring.damping = if (liftSpring.target > liftSpring.value) 0.95f else 1.18f
                    angleSpring.step(dt)
                    liftSpring.step(dt)
                    renderedArmAngle = angleSpring.value
                    renderedArmLift = liftSpring.value
                }
                lastNanos = now
            }
        }
    }

    // Hold the arm slightly lifted for 300ms after releasing a drag so the seek lands cleanly.
    LaunchedEffect(lowerDelayVersion) {
        if (lowerDelayVersion == 0) return@LaunchedEffect
        delay(300L)
        if (!dragging) {
            liftSpring.target = 0f
        }
    }

    val pausedDim by animateFloatAsState(
        targetValue = if (isPlaying) 0f else 1f,
        animationSpec = if (reduced) snap() else tween(durationMillis = 450),
        label = "labelPausedDim",
    )

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val stageSide = minOf(maxWidth, maxHeight)
        val stagePx = with(density) { stageSide.toPx() }.coerceAtLeast(1f)
        val discDiameter = stageSide * 0.86f
        val discDiameterPx = with(density) { discDiameter.roundToPx() }.coerceAtLeast(1)
        val effectiveAlbum = albumTitle.ifBlank { "sonder" }

        val vinylSurface = remember(effectiveAlbum, discDiameterPx, density.density) {
            renderVinylSurfaceBitmap(
                albumTitle = effectiveAlbum,
                sizePx = discDiameterPx,
                density = density.density,
            )
        }
        val ringText = remember(albumTitle) { buildDeadWaxRingText(albumTitle) }

        Box(
            modifier = Modifier
                .size(stageSide)
                .then(artModifier)
                .semantics {
                    contentDescription = turntableDesc
                    if (canSeek) stateDescription = seekHintDesc
                },
        ) {
            // 1. Machined aluminum platter + dark #141416 rubber mat under the disc
            Canvas(modifier = Modifier.fillMaxSize()) {
                val s = size.width / TurntableGeometry.STAGE
                val center = Offset(
                    TurntableGeometry.RECORD_CENTER.x * s,
                    TurntableGeometry.RECORD_CENTER.y * s,
                )
                val platterR = TurntableGeometry.PLATTER_RADIUS * s

                // Platter shadow
                val shadowCenter = Offset(center.x, center.y + 18f * s)
                val shadowRadius = platterR + 36f * s
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color.Black.copy(alpha = 0.58f),
                        0.84f to Color.Black.copy(alpha = 0.45f),
                        1.0f to Color.Transparent,
                        center = shadowCenter,
                        radius = shadowRadius,
                    ),
                    radius = shadowRadius,
                    center = shadowCenter,
                )

                // Brushed aluminum rim lit from upper left (conic-gradient from -24deg)
                drawIntoCanvas { canvas ->
                    val colors = intArrayOf(
                        0xFF8D9096.toInt(),
                        0xFF3A3C41.toInt(),
                        0xFF23252A.toInt(),
                        0xFF5D6066.toInt(),
                        0xFFB9BCC1.toInt(),
                        0xFF8D9096.toInt(),
                    )
                    val positions = floatArrayOf(
                        0f,
                        70f / 360f,
                        150f / 360f,
                        215f / 360f,
                        290f / 360f,
                        1f,
                    )
                    val sweep = SweepGradient(center.x, center.y, colors, positions)
                    val matrix = Matrix().apply { setRotate(-114f, center.x, center.y) }
                    sweep.setLocalMatrix(matrix)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sweep }
                    canvas.nativeCanvas.drawCircle(center.x, center.y, platterR, paint)
                }

                // Platter inner rim hairline & dark #141416 rubber mat
                drawCircle(
                    color = Color.Black.copy(alpha = 0.6f),
                    radius = platterR,
                    center = center,
                    style = Stroke(width = 1f * s),
                )
                drawCircle(
                    color = Color(0xFF141416),
                    radius = platterR * 0.956f,
                    center = center,
                )
            }

            // 2. VinylDisc slot: center (450, 500), radius 430 of 1000
            Box(
                modifier = Modifier
                    .offset(x = stageSide * 0.02f, y = stageSide * 0.07f)
                    .size(discDiameter),
                contentAlignment = Alignment.Center,
            ) {
                // Record shadow on the platter
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2f
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val s = r / TurntableGeometry.RECORD_RADIUS
                    val shadowCenter = Offset(c.x, c.y + 14f * s)
                    val shadowR = r + 32f * s
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to Color.Black.copy(alpha = 0.55f),
                            0.85f to Color.Black.copy(alpha = 0.40f),
                            1.0f to Color.Transparent,
                            center = shadowCenter,
                            radius = shadowR,
                        ),
                        radius = shadowR,
                        center = shadowCenter,
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.04f),
                        radius = r,
                        center = c,
                        style = Stroke(width = 1f),
                    )
                }

                // Still cached VinylDisc surface (grooves + anisotropic sheen + track gaps)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawImage(vinylSurface)
                }

                // Rotating layer: center album art label + dead-wax circular title ring
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            rotationZ = if (reduced) 0f else discAngleDeg
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val labelFilter = remember(pausedDim) {
                        val sat = 1f - 0.45f * pausedDim
                        val bright = 1f - 0.10f * pausedDim
                        val matrix = ColorMatrix().apply { setToSaturation(sat) }
                        val arr = matrix.values
                        arr[0] *= bright
                        arr[1] *= bright
                        arr[2] *= bright
                        arr[5] *= bright
                        arr[6] *= bright
                        arr[7] *= bright
                        arr[10] *= bright
                        arr[11] *= bright
                        arr[12] *= bright
                        ColorFilter.colorMatrix(matrix)
                    }

                    // Center label (44% of disc diameter = inset 28%)
                    Box(
                        modifier = Modifier
                            .fillMaxSize(VinylZones.LABEL)
                            .clip(CircleShape)
                            .background(Color(0xFF26262D)),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Fallback radial gradient behind art
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.radialGradient(
                                        0.0f to Color(0xFF3A3A44),
                                        0.7f to Color(0xFF1C1C22),
                                        1.0f to Color(0xFF16161B),
                                    ),
                                ),
                        )
                        if (artUrl != null) {
                            AsyncImage(
                                model = artUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                colorFilter = labelFilter,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    // Circular dead-wax title ring text along RING_R
                    if (ringText.isNotEmpty()) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val r = size.minDimension / 2f
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val ringR = r * VinylZones.RING_R_FRACTION
                            val circumference = (2.0 * PI * ringR).toFloat()

                            drawIntoCanvas { canvas ->
                                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = android.graphics.Color.argb(51, 255, 255, 255)
                                    typeface = labelTypeface
                                    isFakeBoldText = true
                                    textSize = size.minDimension * 0.015f
                                    letterSpacing = 0.28f
                                }
                                val measured = paint.measureText(ringText)
                                if (measured > 0f && ringText.length > 1) {
                                    val extraPerChar = (circumference - measured) / ringText.length
                                    val adjusted = 0.28f + (extraPerChar / paint.textSize)
                                    paint.letterSpacing = adjusted.coerceIn(0.06f, 0.85f)
                                }
                                val fm = paint.fontMetrics
                                val vOffset = -(fm.ascent + fm.descent) / 2f
                                val circlePath = Path().apply {
                                    addArc(
                                        RectF(cx - ringR, cy - ringR, cx + ringR, cy + ringR),
                                        -90f,
                                        359.9f,
                                    )
                                }
                                canvas.nativeCanvas.drawTextOnPath(ringText, circlePath, 0f, vOffset, paint)
                            }
                        }
                    }
                }

                // Fixed label-light overlay (does not turn)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize(VinylZones.LABEL)
                        .graphicsLayer { alpha = 1f - 0.15f * pausedDim },
                ) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension / 2f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to Color.White.copy(alpha = 0.14f),
                            0.58f to Color.Transparent,
                            center = Offset(size.width * 0.30f, size.height * 0.26f),
                            radius = size.minDimension * 0.58f,
                        ),
                        radius = r,
                        center = c,
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.74f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.35f),
                            center = c,
                            radius = r,
                        ),
                        radius = r,
                        center = c,
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.28f),
                        radius = r - 1.5f,
                        center = c,
                        style = Stroke(width = 3f),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.06f),
                        radius = r - 3.5f,
                        center = c,
                        style = Stroke(width = 1.5f),
                    )
                }

                // Center spindle hole & machined silver pin (fixed)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val discR = size.minDimension / 2f
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val hubR = discR * 0.029f
                    val pinR = hubR * 0.84f

                    // Center hole
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to Color(0xFF030304),
                            0.62f to Color(0xFF030304),
                            0.74f to Color(0xFF111114),
                            0.84f to Color.White.copy(alpha = 0.18f),
                            0.96f to Color.Transparent,
                            center = c,
                            radius = hubR,
                        ),
                        radius = hubR,
                        center = c,
                    )

                    // Pin drop shadow
                    val pinShadowCenter = Offset(c.x + pinR * 0.16f, c.y + pinR * 0.24f)
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.75f),
                        radius = pinR * 1.05f,
                        center = pinShadowCenter,
                    )

                    // Silver machined pin body
                    drawIntoCanvas { canvas ->
                        val colors = intArrayOf(
                            0xFF9A9DA3.toInt(),
                            0xFFD9DBDF.toInt(),
                            0xFFB4B7BC.toInt(),
                            0xFF7D8086.toInt(),
                            0xFF8C8F95.toInt(),
                            0xFF9A9DA3.toInt(),
                        )
                        val pos = floatArrayOf(0f, 70f / 360f, 140f / 360f, 220f / 360f, 300f / 360f, 1f)
                        val sweep = SweepGradient(c.x, c.y, colors, pos)
                        sweep.setLocalMatrix(Matrix().apply { setRotate(110f, c.x, c.y) })
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sweep }
                        canvas.nativeCanvas.drawCircle(c.x, c.y, pinR, paint)
                    }

                    // Concentric tooling mark & upper-left specular dot
                    drawCircle(
                        color = Color.White.copy(alpha = 0.09f),
                        radius = pinR * 0.62f,
                        center = c,
                        style = Stroke(width = 0.8f),
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.25f),
                        radius = pinR * 0.18f,
                        center = c,
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to Color.White.copy(alpha = 0.75f),
                            1.0f to Color.Transparent,
                            center = Offset(c.x - pinR * 0.32f, c.y - pinR * 0.44f),
                            radius = pinR * 0.45f,
                        ),
                        radius = pinR * 0.45f,
                        center = Offset(c.x - pinR * 0.32f, c.y - pinR * 0.44f),
                    )
                }
            }

            // 3. Tonearm layer + drag-to-seek gesture
            val armModifier = Modifier
                .fillMaxSize()
                .pointerInput(canSeek, stagePx) {
                    if (!canSeek) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val scaleToStage = TurntableGeometry.STAGE / stagePx
                        val downStage = down.position * scaleToStage

                        val currentAngle = renderedArmAngle
                        val rad = currentAngle * PI.toFloat() / 180f
                        val tubeStart = Offset(
                            TurntableGeometry.PIVOT.x + 40f * cos(rad),
                            TurntableGeometry.PIVOT.y + 40f * sin(rad),
                        )
                        val tip = TurntableGeometry.stylusAt(currentAngle)
                        val distToArm = distanceToSegment(downStage, tubeStart, tip)
                        val distToHead = hypot(downStage.x - tip.x, downStage.y - tip.y)

                        if (distToArm > 58f && distToHead > 70f) return@awaitEachGesture

                        down.consume()
                        dragStartAngle = currentAngle
                        val grabOffset = currentAngle - TurntableGeometry.angleAroundPivot(downStage)
                        dragAngle = currentAngle.coerceIn(
                            TurntableGeometry.START_ANGLE,
                            TurntableGeometry.END_ANGLE,
                        )
                        dragging = true
                        liftSpring.target = 1f

                        var committed = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                committed = true
                                break
                            }
                            if (change.positionChange() != Offset.Zero) {
                                change.consume()
                                val posStage = change.position * scaleToStage
                                val next = (TurntableGeometry.angleAroundPivot(posStage) + grabOffset)
                                    .coerceIn(TurntableGeometry.START_ANGLE, TurntableGeometry.END_ANGLE)
                                dragAngle = next
                                angleSpring.snap(next)
                                renderedArmAngle = next
                            }
                        }

                        dragging = false
                        if (committed) {
                            val frac = TurntableGeometry.fractionForAngle(dragAngle)
                            pendingSeekTarget = frac
                            pendingSeekUntilNanos = System.nanoTime() + SEEK_HOLD_NANOS
                            latestOnSeek?.invoke(frac)
                        } else {
                            angleSpring.target = dragStartAngle
                        }
                        lowerDelayVersion++
                    }
                }

            Canvas(modifier = armModifier) {
                val s = size.width / TurntableGeometry.STAGE
                val p = TurntableGeometry.PIVOT * s

                // Still plinth / base, anti-skate knob, cueing lever, and U-cradle arm rest
                drawTonearmBaseAndRest(s = s, pivot = p)

                // Dynamic drop shadow of the rotating arm
                val shift = 1.2f + 2.4f * renderedArmLift
                val shadowOffset = Offset(shift * 0.55f * 10f * s, shift * 1.1f * 10f * s)
                val shadowAlpha = (0.80f - 0.30f * renderedArmLift).coerceIn(0.25f, 0.85f)
                drawTonearmShadow(
                    s = s,
                    pivot = p,
                    angleDeg = renderedArmAngle,
                    shadowOffset = shadowOffset,
                    alpha = shadowAlpha,
                )

                // Rotating brushed aluminum arm + headshell + cartridge + stylus
                val liftScale = 1f + 0.025f * renderedArmLift
                rotate(degrees = renderedArmAngle, pivot = p) {
                    scale(scale = liftScale, pivot = p) {
                        drawTonearmBody(s = s, pivot = p)
                    }
                }

                // Scrub arc + tabular timestamp when dragging the tonearm
                if (dragging) {
                    drawTonearmScrubOverlay(
                        s = s,
                        pivot = p,
                        dragAngle = dragAngle,
                        durationMs = durationMs,
                        typeface = labelTypeface,
                    )
                }
            }
        }
    }
    }
}

private fun DrawScope.drawTonearmBaseAndRest(s: Float, pivot: Offset) {
    // Base shadow
    val shadowCenter = Offset(pivot.x + 8f * s, pivot.y + 16f * s)
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color.Black.copy(alpha = 0.55f),
            0.72f to Color.Black.copy(alpha = 0.35f),
            1.0f to Color.Transparent,
            center = shadowCenter,
            radius = 78f * s,
        ),
        radius = 78f * s,
        center = shadowCenter,
    )

    val plinthBrush = Brush.radialGradient(
        0.0f to Color(0xFF2A2C33),
        1.0f to Color(0xFF0C0D10),
        center = Offset(pivot.x - 19f * s, pivot.y - 25f * s),
        radius = 102f * s,
    )

    // Plinth ring
    drawCircle(brush = plinthBrush, radius = 64f * s, center = pivot)
    drawCircle(
        color = Color.White.copy(alpha = 0.10f),
        radius = 64f * s,
        center = pivot,
        style = Stroke(width = 1.5f * s),
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.05f),
        radius = 50f * s,
        center = pivot,
        style = Stroke(width = 1f * s),
    )

    // Anti-skate dial
    val dialCenter = Offset(pivot.x - 52f * s, pivot.y + 86f * s)
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color(0xFF2A2C33),
            1.0f to Color(0xFF0C0D10),
            center = Offset(dialCenter.x - 4f * s, dialCenter.y - 5f * s),
            radius = 24f * s,
        ),
        radius = 15f * s,
        center = dialCenter,
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.12f),
        radius = 15f * s,
        center = dialCenter,
        style = Stroke(width = 1.5f * s),
    )
    drawLine(
        color = Color.White.copy(alpha = 0.45f),
        start = Offset(pivot.x - 52f * s, pivot.y + 76f * s),
        end = Offset(pivot.x - 52f * s, pivot.y + 82f * s),
        strokeWidth = 2f * s,
        cap = StrokeCap.Round,
    )

    // Cueing lever track & knob
    drawRoundRect(
        color = Color(0xFF1D1E23),
        topLeft = Offset(pivot.x + 30f * s, pivot.y + 92f * s),
        size = Size(58f * s, 10f * s),
        cornerRadius = CornerRadius(5f * s, 5f * s),
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.10f),
        topLeft = Offset(pivot.x + 30f * s, pivot.y + 92f * s),
        size = Size(58f * s, 10f * s),
        cornerRadius = CornerRadius(5f * s, 5f * s),
        style = Stroke(width = 1f * s),
    )
    val cueKnob = Offset(pivot.x + 34f * s, pivot.y + 97f * s)
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color(0xFF2A2C33),
            1.0f to Color(0xFF0C0D10),
            center = Offset(cueKnob.x - 2f * s, cueKnob.y - 3f * s),
            radius = 14f * s,
        ),
        radius = 9f * s,
        center = cueKnob,
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.12f),
        radius = 9f * s,
        center = cueKnob,
        style = Stroke(width = 1f * s),
    )

    // Arm rest post & U cradle at REST_ANGLE
    val rest = TurntableGeometry.stylusAt(TurntableGeometry.REST_ANGLE) * s
    drawRoundRect(
        color = Color(0xFF16171B),
        topLeft = Offset(rest.x - 8f * s, rest.y - 4f * s),
        size = Size(16f * s, 40f * s),
        cornerRadius = CornerRadius(6f * s, 6f * s),
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.08f),
        topLeft = Offset(rest.x - 8f * s, rest.y - 4f * s),
        size = Size(16f * s, 40f * s),
        cornerRadius = CornerRadius(6f * s, 6f * s),
        style = Stroke(width = 1f * s),
    )
    val cradle = ComposePath().apply {
        moveTo(rest.x - 16f * s, rest.y - 18f * s)
        lineTo(rest.x - 16f * s, rest.y - 8f * s)
        arcTo(
            rect = androidx.compose.ui.geometry.Rect(
                left = rest.x - 16f * s,
                top = rest.y - 24f * s,
                right = rest.x + 16f * s,
                bottom = rest.y + 8f * s,
            ),
            startAngleDegrees = 180f,
            sweepAngleDegrees = -180f,
            forceMoveTo = false,
        )
        lineTo(rest.x + 16f * s, rest.y - 18f * s)
    }
    drawPath(
        path = cradle,
        color = Color(0xFF3A3C42),
        style = Stroke(width = 5f * s, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawTonearmShadow(
    s: Float,
    pivot: Offset,
    angleDeg: Float,
    shadowOffset: Offset,
    alpha: Float,
) {
    drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((alpha * 185).toInt().coerceIn(0, 255), 0, 0, 0)
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter((7f * s).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }
        val reach = TurntableGeometry.REACH * s
        val shellFrom = pivot.x + (TurntableGeometry.REACH - 78f) * s
        val shellTo = pivot.x + (TurntableGeometry.REACH + 24f) * s

        nc.save()
        nc.translate(shadowOffset.x, shadowOffset.y)
        nc.rotate(angleDeg, pivot.x, pivot.y)

        // Counterweight shadow
        nc.drawRoundRect(
            pivot.x - 116f * s,
            pivot.y - 27f * s,
            pivot.x - 54f * s,
            pivot.y + 27f * s,
            9f * s,
            9f * s,
            paint,
        )
        // Tube shadow
        nc.drawRoundRect(
            pivot.x + 24f * s,
            pivot.y - 9f * s,
            pivot.x + 24f * s + (TurntableGeometry.REACH - 100f) * s,
            pivot.y + 9f * s,
            9f * s,
            9f * s,
            paint,
        )
        // Gimbal shadow
        nc.drawCircle(pivot.x, pivot.y, 34f * s, paint)

        // Headshell shadow
        nc.save()
        nc.rotate(-14f, shellFrom, pivot.y)
        val hsPath = Path().apply {
            moveTo(shellFrom, pivot.y - 17f * s)
            lineTo(shellTo, pivot.y - 13f * s)
            quadTo(shellTo + 6f * s, pivot.y, shellTo, pivot.y + 13f * s)
            lineTo(shellFrom, pivot.y + 17f * s)
            close()
        }
        nc.drawPath(hsPath, paint)
        nc.restore()

        nc.drawCircle(pivot.x + reach, pivot.y, 4f * s, paint)
        nc.restore()
    }
}

private fun DrawScope.drawTonearmBody(s: Float, pivot: Offset) {
    val reach = TurntableGeometry.REACH * s
    val aluAcross = Brush.verticalGradient(
        0.0f to Color(0xFFD6D8DC),
        0.45f to Color(0xFF9A9DA3),
        1.0f to Color(0xFF3F4146),
        startY = pivot.y - 27f * s,
        endY = pivot.y + 27f * s,
    )
    val aluAlong = Brush.verticalGradient(
        0.0f to Color(0xFFECEEF1),
        0.3f to Color(0xFFC3C6CB),
        0.7f to Color(0xFF7F8288),
        1.0f to Color(0xFF46484D),
        startY = pivot.y - 9f * s,
        endY = pivot.y + 9f * s,
    )

    // Counterweight cylinder + 4 knurling grooves + decoupling ring + rear stub
    drawRoundRect(
        brush = aluAcross,
        topLeft = Offset(pivot.x - 116f * s, pivot.y - 27f * s),
        size = Size(62f * s, 54f * s),
        cornerRadius = CornerRadius(9f * s, 9f * s),
    )
    for (dx in intArrayOf(-104, -94, -84, -74)) {
        drawRect(
            color = Color.Black.copy(alpha = 0.32f),
            topLeft = Offset(pivot.x + dx * s, pivot.y - 27f * s),
            size = Size(1.5f * s, 54f * s),
        )
    }
    drawRoundRect(
        color = Color(0xFF0D0D10),
        topLeft = Offset(pivot.x - 54f * s, pivot.y - 15f * s),
        size = Size(9f * s, 30f * s),
        cornerRadius = CornerRadius(2f * s, 2f * s),
    )
    drawRoundRect(
        color = Color(0xFF17181B),
        topLeft = Offset(pivot.x - 46f * s, pivot.y - 8f * s),
        size = Size(30f * s, 16f * s),
        cornerRadius = CornerRadius(3f * s, 3f * s),
    )

    // Brushed aluminum arm tube + specular highlight + underside shadow + collars
    drawRoundRect(
        brush = aluAlong,
        topLeft = Offset(pivot.x + 24f * s, pivot.y - 9f * s),
        size = Size((TurntableGeometry.REACH - 100f) * s, 18f * s),
        cornerRadius = CornerRadius(9f * s, 9f * s),
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.55f),
        topLeft = Offset(pivot.x + 30f * s, pivot.y - 5f * s),
        size = Size((TurntableGeometry.REACH - 112f) * s, 2f * s),
        cornerRadius = CornerRadius(1f * s, 1f * s),
    )
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.35f),
        topLeft = Offset(pivot.x + 30f * s, pivot.y + 6f * s),
        size = Size((TurntableGeometry.REACH - 112f) * s, 1.2f * s),
        cornerRadius = CornerRadius(0.6f * s, 0.6f * s),
    )
    drawRoundRect(
        color = Color(0xFF16171A),
        topLeft = Offset(pivot.x + 26f * s, pivot.y - 11f * s),
        size = Size(34f * s, 22f * s),
        cornerRadius = CornerRadius(4f * s, 4f * s),
    )
    drawRoundRect(
        color = Color(0xFF16171A),
        topLeft = Offset(pivot.x + (TurntableGeometry.REACH - 90f) * s, pivot.y - 11f * s),
        size = Size(16f * s, 22f * s),
        cornerRadius = CornerRadius(3f * s, 3f * s),
    )

    // Tapered headshell rotated -14 deg, carrying cartridge + curved finger lift
    val shellFrom = pivot.x + (TurntableGeometry.REACH - 78f) * s
    val shellTo = pivot.x + (TurntableGeometry.REACH + 24f) * s
    rotate(degrees = -14f, pivot = Offset(shellFrom, pivot.y)) {
        val shellPath = ComposePath().apply {
            moveTo(shellFrom, pivot.y - 17f * s)
            lineTo(shellTo, pivot.y - 13f * s)
            quadraticTo(shellTo + 6f * s, pivot.y, shellTo, pivot.y + 13f * s)
            lineTo(shellFrom, pivot.y + 17f * s)
            close()
        }
        drawPath(path = shellPath, color = Color(0xFF2B2C31))
        drawPath(
            path = shellPath,
            color = Color.White.copy(alpha = 0.16f),
            style = Stroke(width = 1.5f * s, join = StrokeJoin.Round),
        )

        // Cartridge body & center stripe
        drawRoundRect(
            color = Color(0xFF0F0F12),
            topLeft = Offset(shellTo - 52f * s, pivot.y - 12f * s),
            size = Size(42f * s, 24f * s),
            cornerRadius = CornerRadius(3f * s, 3f * s),
        )
        drawRect(
            color = Color.White.copy(alpha = 0.55f),
            topLeft = Offset(shellTo - 52f * s, pivot.y - 1.5f * s),
            size = Size(42f * s, 3f * s),
        )

        // Curved finger lift
        val liftPath = ComposePath().apply {
            moveTo(shellTo - 4f * s, pivot.y - 13f * s)
            quadraticTo(
                shellTo + 6f * s,
                pivot.y - 27f * s,
                shellTo + 18f * s,
                pivot.y - 43f * s,
            )
        }
        drawPath(
            path = liftPath,
            color = Color(0xFFA8ABB0),
            style = Stroke(width = 6f * s, cap = StrokeCap.Round),
        )
    }

    // Gimbal & bearing cap over the pivot
    drawCircle(color = Color(0xFF1B1C20), radius = 34f * s, center = pivot)
    drawCircle(
        color = Color(0xFF5A5C62),
        radius = 34f * s,
        center = pivot,
        style = Stroke(width = 3f * s),
    )
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color(0xFFF4F5F7),
            0.35f to Color(0xFFA7A9AE),
            0.70f to Color(0xFF44464B),
            1.0f to Color(0xFF151517),
            center = Offset(pivot.x - 3.6f * s, pivot.y - 5.4f * s),
            radius = 21f * s,
        ),
        radius = 15f * s,
        center = pivot,
    )

    // Stylus tip
    drawCircle(color = Color(0xFFD0D2D6), radius = 3f * s, center = Offset(pivot.x + reach, pivot.y))
}

private fun DrawScope.drawTonearmScrubOverlay(
    s: Float,
    pivot: Offset,
    dragAngle: Float,
    durationMs: Long,
    typeface: Typeface,
) {
    val arcR = (TurntableGeometry.REACH + 26f) * s
    val arcRect = androidx.compose.ui.geometry.Rect(
        left = pivot.x - arcR,
        top = pivot.y - arcR,
        right = pivot.x + arcR,
        bottom = pivot.y + arcR,
    )
    val trackPath = ComposePath().apply {
        arcTo(
            rect = arcRect,
            startAngleDegrees = TurntableGeometry.START_ANGLE,
            sweepAngleDegrees = TurntableGeometry.END_ANGLE - TurntableGeometry.START_ANGLE,
            forceMoveTo = true,
        )
    }
    drawPath(
        path = trackPath,
        color = Color.White.copy(alpha = 0.18f),
        style = Stroke(width = 6f * s, cap = StrokeCap.Round),
    )

    val doneSweep = (dragAngle - TurntableGeometry.START_ANGLE).coerceAtLeast(0.1f)
    val donePath = ComposePath().apply {
        arcTo(
            rect = arcRect,
            startAngleDegrees = TurntableGeometry.START_ANGLE,
            sweepAngleDegrees = doneSweep,
            forceMoveTo = true,
        )
    }
    drawPath(
        path = donePath,
        color = SonderTokens.Ink,
        style = Stroke(width = 6f * s, cap = StrokeCap.Round),
    )

    if (durationMs > 0L) {
        val frac = TurntableGeometry.fractionForAngle(dragAngle)
        val scrubMs = (frac * durationMs).roundToInt().toLong()
        val label = "${formatDuration(scrubMs)} / ${formatDuration(durationMs)}"
        val rad = dragAngle * PI.toFloat() / 180f
        val r = (TurntableGeometry.REACH + 64f) * s
        val rawX = pivot.x + r * cos(rad)
        val rawY = pivot.y + r * sin(rad)
        drawIntoCanvas { canvas ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 28f * s
                this.typeface = Typeface.create(typeface, Typeface.BOLD)
                fontFeatureSettings = "tnum"
            }
            val textW = paint.measureText(label)
            val x = rawX.coerceIn(16f * s, size.width - textW - 16f * s)
            val y = rawY.coerceIn(36f * s, size.height - 16f * s)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f * s
            paint.color = android.graphics.Color.argb(175, 0, 0, 0)
            canvas.nativeCanvas.drawText(label, x, y, paint)

            paint.style = Paint.Style.FILL
            paint.color = SonderTokens.Ink.toArgb()
            canvas.nativeCanvas.drawText(label, x, y, paint)
        }
    }
}

private fun distanceToSegment(p: Offset, a: Offset, b: Offset): Float {
    val vx = b.x - a.x
    val vy = b.y - a.y
    val lenSq = vx * vx + vy * vy
    if (lenSq <= 1e-4f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * vx + (p.y - a.y) * vy) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * vx
    val projY = a.y + t * vy
    return hypot(p.x - projX, p.y - projY)
}

/**
 * Deterministic 0–1 hash for `i` under `seed` matching `app/src/lib/vinylSurface.ts`.
 */
internal fun vinylHash(i: Int, seed: Double): Double {
    val s = sin(i * 127.1 + seed * 311.7) * 43758.5453
    return s - floor(s)
}

/**
 * Stable FNV-1a seed from album text, matching `seedOf` in `app/src/lib/vinylSurface.ts`.
 */
internal fun seedOf(text: String): Double {
    var h: UInt = 2166136261u
    for (ch in text) {
        h = (h xor ch.code.toUInt()) * 16777619u
    }
    return h.toDouble() / 4294967296.0
}

/**
 * Glossy track-gap radii (fractions of record radius, outermost first), matching `trackGaps`.
 */
internal fun trackGaps(seed: Double): List<Float> {
    val count = 3 + floor(vinylHash(1, seed) * 4.0).toInt()
    val span = VinylZones.PROGRAMME_OUT - VinylZones.PROGRAMME_IN
    val weights = DoubleArray(count + 1) { i -> 0.6 + vinylHash(i + 10, seed) }
    val total = weights.sum()
    val gaps = ArrayList<Float>(count)
    var acc = 0.0
    for (i in 0 until count) {
        acc += weights[i]
        gaps.add((VinylZones.PROGRAMME_OUT - span * (acc / total)).toFloat())
    }
    return gaps
}

internal fun buildDeadWaxRingText(albumTitle: String): String {
    val unit = albumTitle.trim().uppercase()
    if (unit.isEmpty()) return ""
    val piece = "$unit  ·  "
    val ringLength = 2.0 * PI * ((220.0 + 255.0) / 2.0)
    val approxWidth = piece.length * 14.0
    val repeats = max(1, floor(ringLength / approxWidth).toInt())
    return piece.repeat(repeats)
}

private fun createAnisotropicSheenShader(
    center: Float,
    peak: Float,
    power: Double,
    floor: Float = 0f,
): Shader {
    val steps = 120
    val colors = IntArray(steps + 1)
    val positions = FloatArray(steps + 1)
    for (k in 0..steps) {
        val f = k.toFloat() / steps
        val v = abs(cos(f * PI * 2.0)).pow(power).toFloat()
        val alpha = (floor + (peak - floor) * v).coerceIn(0f, 1f)
        colors[k] = android.graphics.Color.argb((alpha * 255f).roundToInt(), 255, 255, 255)
        positions[k] = f
    }
    val shader = SweepGradient(center, center, colors, positions)
    val rotDeg = (VinylZones.LIGHT_AXIS_RAD * 180.0 / PI).toFloat()
    shader.setLocalMatrix(Matrix().apply { setRotate(rotDeg, center, center) })
    return shader
}

private fun buildAnnulusPath(c: Float, innerR: Float, outerR: Float): Path =
    Path().apply {
        fillType = Path.FillType.EVEN_ODD
        addCircle(c, c, outerR, Path.Direction.CW)
        addCircle(c, c, innerR, Path.Direction.CW)
    }

/**
 * Renders the still vinyl disc surface into a cached offscreen [ImageBitmap] once per album/size.
 */
internal fun renderVinylSurfaceBitmap(
    albumTitle: String,
    sizePx: Int,
    density: Float,
): ImageBitmap {
    val safeSize = sizePx.coerceAtLeast(16)
    val bitmap = AndroidBitmap.createBitmap(safeSize, safeSize, AndroidBitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val c = safeSize / 2f
    val r = c
    val px = density.coerceIn(1f, 3f)
    val seed = seedOf(albumTitle.ifBlank { "sonder" })

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    // Clip whole disc to circle
    val discClip = Path().apply { addCircle(c, c, r, Path.Direction.CW) }
    canvas.save()
    canvas.clipPath(discClip)

    // Black vinyl body (#0b0b0d)
    fillPaint.shader = null
    fillPaint.color = 0xFF0B0B0D.toInt()
    canvas.drawCircle(c, c, r, fillPaint)

    val pIn = VinylZones.PROGRAMME_IN * r
    val pOut = VinylZones.PROGRAMME_OUT * r

    // Loud & quiet programme bands
    val band = 2.2f * px
    var i = 0
    var pos = pIn
    while (pos < pOut) {
        val slow = 0.5 + 0.5 * sin(i * 0.17 + seed * 40.0 + 1.4 * sin(i * 0.031 + seed * 9.0))
        val fine = vinylHash(i, seed)
        val dark = min(0.5, 0.04 + 0.22 * fine * fine + 0.22 * slow)
        strokePaint.shader = null
        strokePaint.strokeWidth = band
        strokePaint.color = android.graphics.Color.argb((dark * 255.0).roundToInt(), 0, 0, 0)
        canvas.drawCircle(c, c, pos + band / 2f, strokePaint)
        pos += band
        i++
    }

    // Fine concentric grooves (~1px apart)
    strokePaint.shader = null
    strokePaint.strokeWidth = 0.45f * px
    strokePaint.color = android.graphics.Color.argb((0.045f * 255f).roundToInt(), 255, 255, 255)
    var grooveR = pIn
    while (grooveR < pOut) {
        canvas.drawCircle(c, c, grooveR, strokePaint)
        grooveR += 1.15f * px
    }

    // Broad anisotropic sheen across programme grooves
    canvas.save()
    canvas.clipPath(buildAnnulusPath(c, pIn, pOut))
    fillPaint.shader = createAnisotropicSheenShader(c, peak = 0.26f, power = 3.5, floor = 0.02f)
    canvas.drawRect(0f, 0f, safeSize.toFloat(), safeSize.toFloat(), fillPaint)
    canvas.restore()

    // Glossy track gaps
    val gapWidth = max(1.6f * px, r * 0.0055f)
    val gapSheen = createAnisotropicSheenShader(c, peak = 0.32f, power = 90.0)
    for (g in trackGaps(seed)) {
        val gr = g * r
        strokePaint.shader = null
        strokePaint.strokeWidth = gapWidth
        strokePaint.color = android.graphics.Color.argb((0.55f * 255f).roundToInt(), 0, 0, 0)
        canvas.drawCircle(c, c, gr, strokePaint)

        strokePaint.strokeWidth = gapWidth * 0.5f
        strokePaint.shader = gapSheen
        canvas.drawCircle(c, c, gr, strokePaint)
    }

    // Lead-in by rim
    canvas.save()
    canvas.clipPath(buildAnnulusPath(c, pOut, VinylZones.LEAD_IN_OUT * r))
    fillPaint.shader = null
    fillPaint.color = 0xFF0D0D10.toInt()
    canvas.drawRect(0f, 0f, safeSize.toFloat(), safeSize.toFloat(), fillPaint)
    fillPaint.shader = createAnisotropicSheenShader(c, peak = 0.09f, power = 40.0, floor = 0.008f)
    canvas.drawRect(0f, 0f, safeSize.toFloat(), safeSize.toFloat(), fillPaint)
    canvas.restore()

    // Dead wax run-out area around the label
    canvas.save()
    canvas.clipPath(buildAnnulusPath(c, VinylZones.LABEL * r, VinylZones.RUN_OUT * r))
    fillPaint.shader = null
    fillPaint.color = 0xFF0E0E11.toInt()
    canvas.drawRect(0f, 0f, safeSize.toFloat(), safeSize.toFloat(), fillPaint)
    fillPaint.shader = createAnisotropicSheenShader(c, peak = 0.06f, power = 60.0, floor = 0.006f)
    canvas.drawRect(0f, 0f, safeSize.toFloat(), safeSize.toFloat(), fillPaint)
    canvas.restore()

    // Run-out groove + glint
    strokePaint.shader = null
    strokePaint.strokeWidth = max(1.2f * px, r * 0.004f)
    strokePaint.color = android.graphics.Color.argb((0.60f * 255f).roundToInt(), 0, 0, 0)
    canvas.drawCircle(c, c, VinylZones.RUN_OUT * r, strokePaint)

    strokePaint.strokeWidth = 0.6f * px
    strokePaint.shader = createAnisotropicSheenShader(c, peak = 0.28f, power = 70.0)
    canvas.drawCircle(c, c, VinylZones.RUN_OUT * r + px, strokePaint)

    // Raised outer lip + rounded rim highlight
    canvas.save()
    canvas.clipPath(buildAnnulusPath(c, VinylZones.LIP_IN * r, r))
    fillPaint.shader = null
    fillPaint.color = 0xFF0F0F12.toInt()
    canvas.drawRect(0f, 0f, safeSize.toFloat(), safeSize.toFloat(), fillPaint)
    fillPaint.shader = createAnisotropicSheenShader(c, peak = 0.08f, power = 4.0)
    canvas.drawRect(0f, 0f, safeSize.toFloat(), safeSize.toFloat(), fillPaint)
    canvas.restore()

    strokePaint.strokeWidth = max(0.8f * px, r * 0.003f)
    strokePaint.shader = createAnisotropicSheenShader(c, peak = 0.38f, power = 10.0, floor = 0.05f)
    canvas.drawCircle(c, c, r * 0.99f, strokePaint)

    strokePaint.shader = null
    strokePaint.strokeWidth = 1.2f * px
    strokePaint.color = android.graphics.Color.argb((0.60f * 255f).roundToInt(), 0, 0, 0)
    canvas.drawCircle(c, c, r - 0.6f * px, strokePaint)

    canvas.restore()
    return bitmap.asImageBitmap()
}
