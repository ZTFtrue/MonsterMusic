package com.ztftrue.music.ui.play.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.play.AudioDataRepository
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Milkdrop-inspired feedback-warp audio visualizer.
 * Uses an offscreen feedback buffer with radial zoom/rotation trails and
 * multi-preset audio-reactive neon geometry synchronized to 32-band FFT data.
 */
@Composable
fun MilkdropVisualizer(
    musicViewModel: MusicViewModel,
    modifier: Modifier = Modifier
) {
    val barCount = 32
    val rawMagnitudes = remember { FloatArray(barCount) }
    val smoothMagnitudes = remember { FloatArray(barCount) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val windowInfo = LocalWindowInfo.current
    val isWindowFocused = windowInfo.isWindowFocused
    val isPlaying = musicViewModel.playStatus.value

    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var isSettled by remember { mutableStateOf(!isPlaying) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) isSettled = false
    }

    val shouldRun = isWindowFocused && isResumed && (isPlaying || !isSettled)
    var frameTick by remember { mutableLongStateOf(0L) }
    val lastFrameTimeHolder = remember { LongArray(1) { 0L } }

    LaunchedEffect(shouldRun) {
        if (!shouldRun) {
            lastFrameTimeHolder[0] = 0L
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { frameNanos ->
                frameTick = frameNanos
            }
        }
    }

    // Offscreen feedback buffers & reusable Paint/Path/Matrix (zero per-frame allocations)
    val state = remember { MilkdropRenderState() }

    DisposableEffect(Unit) {
        onDispose { state.release() }
    }

    Canvas(modifier = modifier.fillMaxSize().clipToBounds()) {
        if (!shouldRun && frameTick == 0L) return@Canvas
        val currentFrameNanos = frameTick
        if (currentFrameNanos == 0L) return@Canvas

        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val lastTime = lastFrameTimeHolder[0]
        val dt = if (lastTime != 0L) {
            ((currentFrameNanos - lastTime) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        } else {
            1f / 60f
        }
        lastFrameTimeHolder[0] = currentFrameNanos

        val hasData = if (isPlaying) {
            AudioDataRepository.getLatestVisualizationData(rawMagnitudes)
        } else {
            rawMagnitudes.fill(0f)
            false
        }

        val attackFactor = 1f - exp(-26f * dt)
        val decayFactor = 1f - exp(-10f * dt)
        var maxSmooth = 0f
        for (i in 0 until barCount) {
            val target = if (hasData) rawMagnitudes[i].coerceIn(0f, 1.5f) else 0f
            val cur = smoothMagnitudes[i]
            val factor = if (target > cur) attackFactor else decayFactor
            val updated = cur + (target - cur) * factor
            smoothMagnitudes[i] = if (updated < 0.002f) 0f else updated
            if (smoothMagnitudes[i] > maxSmooth) maxSmooth = smoothMagnitudes[i]
        }

        if (!isPlaying && maxSmooth < 0.002f && state.energy < 0.002f) {
            isSettled = true
        }

        state.ensureBuffers(w.toInt(), h.toInt())
        state.renderFrame(smoothMagnitudes, dt)

        val displayBitmap = state.imageBitmap ?: return@Canvas
        drawImage(
            image = displayBitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(displayBitmap.width, displayBitmap.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(w.toInt(), h.toInt())
        )
    }
}

private class MilkdropRenderState {
    private var bufW = 0
    private var bufH = 0
    private var frontBitmap: Bitmap? = null
    private var backBitmap: Bitmap? = null
    private var frontCanvas: AndroidCanvas? = null
    private var backCanvas: AndroidCanvas? = null
    var imageBitmap: androidx.compose.ui.graphics.ImageBitmap? = null
        private set

    private var elapsedSec = 0f
    var energy = 0f
        private set
    private var beatPulse = 0f
    private var prevBass = 0f
    private var hueBase = 210f

    private val warpMatrix = Matrix()
    private val fadePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        alpha = 232
    }
    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val pathA = Path()
    private val pathB = Path()
    private val hsv = FloatArray(3)

    fun ensureBuffers(viewW: Int, viewH: Int) {
        val maxDim = max(viewW, viewH).coerceAtLeast(1)
        val scale = if (maxDim > 540) 540f / maxDim else 0.6f
        val targetW = (viewW * scale).toInt().coerceIn(120, 540)
        val targetH = (viewH * scale).toInt().coerceIn(120, 540)
        if (targetW == bufW && targetH == bufH && frontBitmap != null) return

        release()
        bufW = targetW
        bufH = targetH
        frontBitmap = createBitmap(bufW, bufH, Bitmap.Config.ARGB_8888)
        backBitmap = createBitmap(bufW, bufH, Bitmap.Config.ARGB_8888)
        frontCanvas = AndroidCanvas(frontBitmap!!)
        backCanvas = AndroidCanvas(backBitmap!!)
        imageBitmap = frontBitmap!!.asImageBitmap()
    }

    fun renderFrame(bands: FloatArray, dt: Float) {
        val fCanvas = frontCanvas ?: return
        val bCanvas = backCanvas ?: return
        val fBmp = frontBitmap ?: return
        val bBmp = backBitmap ?: return

        elapsedSec += dt

        var bass = 0f
        for (i in 0..5) bass += bands[i]
        bass /= 6f

        var mid = 0f
        for (i in 6..16) mid += bands[i]
        mid /= 11f

        var treble = 0f
        for (i in 17..31) treble += bands[i]
        treble /= 15f

        val instantEnergy = (bass * 0.5f + mid * 0.35f + treble * 0.15f).coerceIn(0f, 1.5f)
        energy += (instantEnergy - energy) * (1f - exp(-12f * dt))

        val bassDelta = bass - prevBass
        prevBass = bass
        if (bassDelta > 0.08f && bass > 0.25f) {
            beatPulse = min(1.0f, beatPulse + bassDelta * 2.2f)
        }
        beatPulse *= exp(-7f * dt)

        hueBase = (hueBase + dt * (24f + energy * 90f) + beatPulse * 12f) % 360f

        val cx = bufW * 0.5f
        val cy = bufH * 0.5f
        val minDim = min(bufW, bufH).toFloat()

        // Preset cycles smoothly every 16 seconds: 0 = Warp Tunnel, 1 = Kaleidoscope Star, 2 = Lissajous Plasma
        val preset = ((elapsedSec / 16f).toInt()) % 3

        // 1. Feedback warp: zoom + slight rotation from previous frame into backBitmap
        bCanvas.drawRect(0f, 0f, bufW.toFloat(), bufH.toFloat(), clearPaint)
        val zoom = when (preset) {
            0 -> 1.018f + bass * 0.045f + beatPulse * 0.025f
            1 -> 1.012f + mid * 0.035f
            else -> 1.015f + bass * 0.03f
        }
        val rotDeg = when (preset) {
            0 -> (mid - treble) * 2.2f + sin(elapsedSec * 0.7f) * 0.45f
            1 -> (bass - mid) * 2.8f + cos(elapsedSec * 0.5f) * 0.6f
            else -> sin(elapsedSec * 0.9f) * 1.1f
        }
        fadePaint.alpha = (224 + (energy * 18f).toInt()).coerceIn(216, 242)

        warpMatrix.reset()
        warpMatrix.postTranslate(-cx, -cy)
        warpMatrix.postScale(zoom, zoom)
        warpMatrix.postRotate(rotDeg)
        warpMatrix.postTranslate(cx, cy)
        bCanvas.drawBitmap(fBmp, warpMatrix, fadePaint)

        // 2. Draw new audio-reactive Milkdrop geometry on backCanvas
        when (preset) {
            0 -> drawWarpTunnelWave(bCanvas, cx, cy, minDim, bands, bass, treble)
            1 -> drawKaleidoscopeStar(bCanvas, cx, cy, minDim, bands, bass, mid, treble)
            else -> drawPlasmaLissajous(bCanvas, cx, cy, minDim, bands, bass, mid, treble)
        }

        // 3. Copy backBitmap -> frontBitmap for display & next frame's feedback
        fCanvas.drawRect(0f, 0f, bufW.toFloat(), bufH.toFloat(), clearPaint)
        fCanvas.drawBitmap(bBmp, 0f, 0f, null)
    }

    private fun colorFromHsv(hue: Float, sat: Float, value: Float, alpha: Int): Int {
        hsv[0] = ((hue % 360f) + 360f) % 360f
        hsv[1] = sat.coerceIn(0f, 1f)
        hsv[2] = value.coerceIn(0f, 1f)
        val rgb = AndroidColor.HSVToColor(hsv)
        return AndroidColor.argb(
            alpha.coerceIn(0, 255),
            AndroidColor.red(rgb),
            AndroidColor.green(rgb),
            AndroidColor.blue(rgb)
        )
    }

    private fun drawWarpTunnelWave(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        minDim: Float,
        bands: FloatArray,
        bass: Float,
        treble: Float
    ) {
        val baseR = minDim * (0.19f + bass * 0.12f + beatPulse * 0.05f)
        val points = 96
        pathA.reset()
        for (i in 0..points) {
            val idx = i % points
            val t = idx.toFloat() / points
            val angle = t * (2f * PI.toFloat()) + elapsedSec * 0.55f
            val bandPos = (absSinIndex(t) * 31f).toInt().coerceIn(0, 31)
            val amp = bands[bandPos]
            val ripple = sin(angle * 6f + elapsedSec * 3.5f) * (treble * minDim * 0.04f)
            val r = baseR + amp * minDim * 0.16f + ripple
            val x = cx + cos(angle) * r
            val y = cy + sin(angle) * r
            if (i == 0) pathA.moveTo(x, y) else pathA.lineTo(x, y)
        }
        pathA.close()

        glowPaint.strokeWidth = max(4f, minDim * 0.022f)
        glowPaint.color = colorFromHsv(hueBase, 0.9f, 1.0f, 110)
        canvas.drawPath(pathA, glowPaint)

        corePaint.strokeWidth = max(1.8f, minDim * 0.008f)
        corePaint.color = colorFromHsv(hueBase + 35f, 0.65f, 1.0f, 235)
        canvas.drawPath(pathA, corePaint)
    }

    private fun drawKaleidoscopeStar(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        minDim: Float,
        bands: FloatArray,
        bass: Float,
        mid: Float,
        treble: Float
    ) {
        val symmetry = 8
        val stepAngle = (2f * PI.toFloat()) / symmetry
        pathA.reset()
        pathB.reset()

        for (s in 0 until symmetry) {
            val baseAngle = s * stepAngle + elapsedSec * 0.45f
            for (k in 0..10) {
                val frac = k / 10f
                val band = bands[(k * 3).coerceIn(0, 31)]
                val r = minDim * (0.06f + frac * (0.28f + bass * 0.12f))
                val swing = sin(frac * 5f - elapsedSec * 4f) * (0.14f + mid * 0.25f) + band * 0.18f
                val a1 = baseAngle + swing
                val a2 = baseAngle - swing
                val x1 = cx + cos(a1) * r
                val y1 = cy + sin(a1) * r
                val x2 = cx + cos(a2) * r
                val y2 = cy + sin(a2) * r
                if (k == 0) {
                    pathA.moveTo(x1, y1)
                    pathB.moveTo(x2, y2)
                } else {
                    pathA.lineTo(x1, y1)
                    pathB.lineTo(x2, y2)
                }
            }
        }

        glowPaint.strokeWidth = max(3.5f, minDim * 0.018f)
        glowPaint.color = colorFromHsv(hueBase + 140f, 0.95f, 1.0f, 100)
        canvas.drawPath(pathA, glowPaint)
        canvas.drawPath(pathB, glowPaint)

        corePaint.strokeWidth = max(1.5f, minDim * 0.007f)
        corePaint.color = colorFromHsv(hueBase + 180f, 0.6f, 1.0f, 230)
        canvas.drawPath(pathA, corePaint)
        canvas.drawPath(pathB, corePaint)

        // Treble sparkles
        if (treble > 0.08f) {
            dotPaint.color = colorFromHsv(hueBase + 60f, 0.5f, 1.0f, (160 + treble * 95).toInt())
            val dotR = max(2f, minDim * (0.006f + treble * 0.01f))
            for (s in 0 until symmetry) {
                val a = s * stepAngle + elapsedSec * 0.45f
                val r = minDim * (0.26f + treble * 0.15f)
                canvas.drawCircle(cx + cos(a) * r, cy + sin(a) * r, dotR, dotPaint)
            }
        }
    }

    private fun drawPlasmaLissajous(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        minDim: Float,
        bands: FloatArray,
        bass: Float,
        mid: Float,
        treble: Float
    ) {
        val points = 120
        val rx = minDim * (0.26f + bass * 0.14f)
        val ry = minDim * (0.26f + mid * 0.14f)
        val phase = elapsedSec * 1.4f

        pathA.reset()
        for (i in 0..points) {
            val t = (i.toFloat() / points) * (2f * PI.toFloat())
            val band = bands[(i * 31 / points).coerceIn(0, 31)]
            val mod = 1f + band * 0.35f + treble * 0.12f * sin(t * 7f + elapsedSec * 5f)
            val x = cx + sin(t * 3f + phase) * rx * mod
            val y = cy + sin(t * 2f + phase * 0.7f) * ry * mod
            if (i == 0) pathA.moveTo(x, y) else pathA.lineTo(x, y)
        }

        glowPaint.strokeWidth = max(4f, minDim * 0.022f)
        glowPaint.color = colorFromHsv(hueBase + 270f, 0.92f, 1.0f, 115)
        canvas.drawPath(pathA, glowPaint)

        corePaint.strokeWidth = max(1.6f, minDim * 0.0075f)
        corePaint.color = colorFromHsv(hueBase + 310f, 0.55f, 1.0f, 240)
        canvas.drawPath(pathA, corePaint)
    }

    private fun absSinIndex(t: Float): Float {
        // Mirror 0..1 -> 0..1..0 so left/right seam of polar ring stays continuous
        return if (t <= 0.5f) t * 2f else (1f - t) * 2f
    }

    fun release() {
        frontBitmap?.recycle()
        backBitmap?.recycle()
        frontBitmap = null
        backBitmap = null
        frontCanvas = null
        backCanvas = null
        imageBitmap = null
        bufW = 0
        bufH = 0
    }
}
