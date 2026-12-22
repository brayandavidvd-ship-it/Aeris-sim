package com.example.ui.components

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.animation.LinearInterpolator
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CockpitDeep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Controlador de fondo borroso estático ("glass-lite") para menús.
 * - Captura un único frame reducido (320×180) del GLSurfaceView vía PixelCopy (API >= 24).
 * - Desenfoque en API >= 31 con RenderEffect sobre la imagen estática cacheada (jamás en vivo sobre el 3D).
 * - Fallback en API 24–30 con box blur de 2 pasadas en Dispatchers.Default.
 * - Solo se refresca al abrir un menú, cambiar de paso y 300 ms tras cambiar clima u hora.
 */
@Stable
class MenuBackdropState {
    var currentBitmap by mutableStateOf<ImageBitmap?>(null)
        private set
    var previousBitmap by mutableStateOf<ImageBitmap?>(null)
        private set
    var crossfadeProgress by mutableStateOf(1f)
        private set
    var rootWidthPx by mutableIntStateOf(1)
        internal set
    var rootHeightPx by mutableIntStateOf(1)
        internal set

    private var rawCurrent: Bitmap? = null
    private var rawPrevious: Bitmap? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pendingJob: Job? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var fadeAnimator: ValueAnimator? = null
    private var bitmapGeneration = 0
    private var disposed = false

    fun requestCapture(surfaceView: SurfaceView?, delayMs: Long = 0L) {
        if (disposed || surfaceView == null) return
        pendingJob?.cancel()
        pendingJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            var attempts = 0
            while (!disposed && attempts < 6) {
                if (surfaceView.isAttachedToWindow &&
                    surfaceView.width > 0 &&
                    surfaceView.height > 0 &&
                    surfaceView.holder.surface.isValid
                ) {
                    captureReducedFrame(surfaceView)
                    return@launch
                }
                attempts++
                delay(100L)
            }
        }
    }

    private fun captureReducedFrame(surfaceView: SurfaceView) {
        val w = 320
        val h = 180
        val target = try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) {
            return
        }
        try {
            PixelCopy.request(
                surfaceView,
                target,
                { result ->
                    if (disposed) {
                        if (!target.isRecycled) target.recycle()
                        return@request
                    }
                    if (result != PixelCopy.SUCCESS) {
                        if (!target.isRecycled) target.recycle()
                        return@request
                    }
                    scope.launch {
                        val processed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            // En API >= 31 el blur ligero se aplica con RenderEffect sobre la copia estática.
                            target
                        } else {
                            withContext(Dispatchers.Default) {
                                blurTwoPassBox(target, radius = 6)
                            }.also {
                                if (it !== target && !target.isRecycled) target.recycle()
                            }
                        }
                        if (disposed) {
                            if (!processed.isRecycled) processed.recycle()
                            return@launch
                        }
                        swapBitmap(processed)
                    }
                },
                mainHandler
            )
        } catch (_: Throwable) {
            if (!target.isRecycled) target.recycle()
        }
    }

    private fun swapBitmap(next: Bitmap) {
        bitmapGeneration++
        fadeAnimator?.cancel()
        fadeAnimator = null

        val oldPrev = rawPrevious
        rawPrevious = rawCurrent
        previousBitmap = currentBitmap
        rawCurrent = next
        currentBitmap = next.asImageBitmap()
        if (oldPrev != null && oldPrev !== rawCurrent && oldPrev !== rawPrevious && !oldPrev.isRecycled) {
            oldPrev.recycle()
        }

        if (previousBitmap == null) {
            crossfadeProgress = 1f
            return
        }

        val gen = bitmapGeneration
        crossfadeProgress = 0f
        fadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 250L
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                if (!disposed && bitmapGeneration == gen) {
                    crossfadeProgress = anim.animatedValue as Float
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!disposed && bitmapGeneration == gen) {
                        crossfadeProgress = 1f
                        finishCrossfade()
                    }
                }
            })
            start()
        }
    }

    private fun finishCrossfade() {
        val finishedPrev = rawPrevious
        previousBitmap = null
        rawPrevious = null
        if (finishedPrev != null && finishedPrev !== rawCurrent && !finishedPrev.isRecycled) {
            finishedPrev.recycle()
        }
    }

    fun clear() {
        bitmapGeneration++
        pendingJob?.cancel()
        fadeAnimator?.cancel()
        fadeAnimator = null
        crossfadeProgress = 1f
        currentBitmap = null
        previousBitmap = null
        val a = rawCurrent
        val b = rawPrevious
        rawCurrent = null
        rawPrevious = null
        if (a != null && !a.isRecycled) a.recycle()
        if (b != null && b !== a && !b.isRecycled) b.recycle()
    }

    fun dispose() {
        disposed = true
        clear()
        scope.cancel()
    }
}

val LocalMenuBackdrop = compositionLocalOf<MenuBackdropState?> { null }

@Composable
fun rememberMenuBackdropState(): MenuBackdropState {
    val state = remember { MenuBackdropState() }
    val rootView = LocalView.current
    LaunchedEffect(rootView.width, rootView.height) {
        if (rootView.width > 0 && rootView.height > 0) {
            state.rootWidthPx = rootView.width
            state.rootHeightPx = rootView.height
        }
    }
    DisposableEffect(Unit) {
        onDispose { state.dispose() }
    }
    return state
}

/** Blur de caja de 2 pasadas en CPU (API < 31), ejecutado fuera del hilo principal. */
private fun blurTwoPassBox(src: Bitmap, radius: Int): Bitmap {
    val w = src.width
    val h = src.height
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val srcPx = IntArray(w * h)
    val mid = IntArray(w * h)
    val tmpPx = IntArray(w * h)
    src.getPixels(srcPx, 0, w, 0, 0, w, h)

    repeat(2) {
        val input = if (it == 0) srcPx else tmpPx
        // Pasada horizontal
        for (y in 0 until h) {
            val rowOff = y * w
            var rSum = 0; var gSum = 0; var bSum = 0
            val diam = radius * 2 + 1
            for (k in -radius..radius) {
                val x = k.coerceIn(0, w - 1)
                val c = input[rowOff + x]
                rSum += (c ushr 16) and 0xFF
                gSum += (c ushr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (x in 0 until w) {
                mid[rowOff + x] = (0xFF shl 24) or ((rSum / diam) shl 16) or ((gSum / diam) shl 8) or (bSum / diam)
                val xOut = (x - radius).coerceIn(0, w - 1)
                val xIn = (x + radius + 1).coerceIn(0, w - 1)
                val cOut = input[rowOff + xOut]
                val cIn = input[rowOff + xIn]
                rSum += ((cIn ushr 16) and 0xFF) - ((cOut ushr 16) and 0xFF)
                gSum += ((cIn ushr 8) and 0xFF) - ((cOut ushr 8) and 0xFF)
                bSum += (cIn and 0xFF) - (cOut and 0xFF)
            }
        }
        // Pasada vertical
        val diam = radius * 2 + 1
        for (x in 0 until w) {
            var rSum = 0; var gSum = 0; var bSum = 0
            for (k in -radius..radius) {
                val y = k.coerceIn(0, h - 1)
                val c = mid[y * w + x]
                rSum += (c ushr 16) and 0xFF
                gSum += (c ushr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (y in 0 until h) {
                tmpPx[y * w + x] = (0xFF shl 24) or ((rSum / diam) shl 16) or ((gSum / diam) shl 8) or (bSum / diam)
                val yOut = (y - radius).coerceIn(0, h - 1)
                val yIn = (y + radius + 1).coerceIn(0, h - 1)
                val cOut = mid[yOut * w + x]
                val cIn = mid[yIn * w + x]
                rSum += ((cIn ushr 16) and 0xFF) - ((cOut ushr 16) and 0xFF)
                gSum += ((cIn ushr 8) and 0xFF) - ((cOut ushr 8) and 0xFF)
                bSum += (cIn and 0xFF) - (cOut and 0xFF)
            }
        }
    }
    out.setPixels(tmpPx, 0, w, 0, 0, w, h)
    return out
}

/**
 * Panel reutilizable "glass-lite" para menús:
 * a) Backdrop borroso del paisaje recortado con la forma del panel (alineado en coordenadas de pantalla).
 * b) Tinte equilibrado de superficie (55–65% opacidad).
 * c) Degradado vertical de luz sutil (blanco 8% arriba -> 0% abajo).
 * d) Borde fino de 1 dp blanco ~14% con arco superior ligeramente más claro.
 * e) Sombra suave.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    tintColor: Color = CockpitDeep,
    tintAlpha: Float = 0.60f,
    shadowElevation: Dp = 10.dp,
    borderHighlightAlpha: Float = 0.24f,
    borderBaseAlpha: Float = 0.12f,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = LocalMenuBackdrop.current
    var originInRoot by remember { mutableStateOf(Offset.Zero) }
    val cachedBlurEffect = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AndroidRenderEffect
                .createBlurEffect(14f, 14f, Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        } else null
    }
    val blurModifier = if (cachedBlurEffect != null) {
        Modifier.graphicsLayer { renderEffect = cachedBlurEffect }
    } else Modifier

    val borderBrush = remember(borderHighlightAlpha, borderBaseAlpha) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = borderHighlightAlpha),
                Color.White.copy(alpha = borderBaseAlpha),
                Color.White.copy(alpha = borderBaseAlpha * 0.65f)
            )
        )
    }
    val sheenBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.02f),
                Color.Transparent
            )
        )
    }

    Box(
        modifier = modifier
            .shadow(shadowElevation, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f))
            .onGloballyPositioned { coords ->
                val p = coords.positionInRoot()
                if (p != originInRoot) originInRoot = p
            }
            .clip(shape)
    ) {
        // Capa a) Backdrop borroso alineado con el paisaje real detrás del panel
        if (backdrop != null && (backdrop.currentBitmap != null || backdrop.previousBitmap != null)) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(blurModifier)
                    .drawBehind {
                        val rw = backdrop.rootWidthPx.coerceAtLeast(1)
                        val rh = backdrop.rootHeightPx.coerceAtLeast(1)
                        val ox = -originInRoot.x.roundToInt()
                        val oy = -originInRoot.y.roundToInt()
                        val prev = backdrop.previousBitmap
                        val curr = backdrop.currentBitmap
                        val t = backdrop.crossfadeProgress
                        if (prev != null && t < 1f) {
                            drawImage(
                                image = prev,
                                dstOffset = IntOffset(ox, oy),
                                dstSize = IntSize(rw, rh),
                                alpha = 1f
                            )
                        }
                        if (curr != null) {
                            drawImage(
                                image = curr,
                                dstOffset = IntOffset(ox, oy),
                                dstSize = IntSize(rw, rh),
                                alpha = if (prev != null) t else 1f
                            )
                        }
                    }
            )
        }

        // Capa b) Tinte equilibrado + Capa c) Luz superior sutil
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(tintColor.copy(alpha = tintAlpha))
                .background(sheenBrush)
        )

        // Contenido
        content()

        // Capa d) Borde fino 1dp con arco superior ligeramente más claro
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(BorderStroke(1.dp, borderBrush), shape)
        )
    }
}

/** Píldora glass-lite reutilizable (chips, botones secundarios, badges de estado). */
@Composable
fun GlassPill(
    modifier: Modifier = Modifier,
    tintColor: Color = CockpitDeep,
    tintAlpha: Float = 0.56f,
    borderColor: Color = Color.White.copy(alpha = 0.16f),
    useBackdrop: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(50)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = if (pressed && onClick != null) 0.96f else 1f
    val clickMod = if (onClick != null) {
        Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
    } else Modifier

    val inner: @Composable BoxScope.() -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }

    if (useBackdrop) {
        GlassPanel(
            shape = shape,
            tintColor = tintColor,
            tintAlpha = if (pressed) (tintAlpha + 0.10f).coerceAtMost(0.85f) else tintAlpha,
            shadowElevation = 4.dp,
            borderHighlightAlpha = if (pressed) 0.34f else 0.22f,
            borderBaseAlpha = 0.12f,
            modifier = modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(clickMod),
            content = inner
        )
    } else {
        HudGlassSurface(
            shape = shape,
            tintColor = tintColor,
            tintAlpha = if (pressed) (tintAlpha + 0.12f).coerceAtMost(0.75f) else tintAlpha,
            borderColor = borderColor,
            modifier = modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(clickMod),
            content = inner
        )
    }
}

/**
 * Variante HUD (en vuelo): sin backdrop y sin blur NUNCA.
 * Tinte translúcido 0.38–0.50 con borde fino de 1 dp y brillo vertical discreto.
 */
@Composable
fun HudGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(50),
    tintColor: Color = CockpitDeep,
    tintAlpha: Float = 0.44f,
    borderColor: Color = Color.White.copy(alpha = 0.15f),
    cornerRadiusDp: Dp = 24.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val safeAlpha = tintAlpha.coerceIn(0.32f, 0.72f)
    Box(
        modifier = modifier
            .clip(shape)
            .drawWithCache {
                val r = cornerRadiusDp.toPx()
                val sheen = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.08f),
                        Color.Transparent
                    )
                )
                onDrawBehind {
                    drawRoundRect(color = tintColor.copy(alpha = safeAlpha), cornerRadius = CornerRadius(r, r))
                    drawRoundRect(brush = sheen, cornerRadius = CornerRadius(r, r))
                    drawRoundRect(
                        color = borderColor,
                        cornerRadius = CornerRadius(r, r),
                        style = Stroke(width = 1.dp.toPx()),
                        topLeft = Offset(0.5f, 0.5f),
                        size = Size((size.width - 1f).coerceAtLeast(0f), (size.height - 1f).coerceAtLeast(0f))
                    )
                }
            },
        content = content
    )
}

/** Botón píldora táctil mínimo 48 dp en variante glass-lite (para menús). */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tintColor: Color = CockpitDeep,
    tintAlpha: Float = 0.58f,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(50)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Surface(
        color = Color.Transparent,
        shape = shape,
        modifier = modifier
            .heightIn(min = 48.dp)
            .graphicsLayer {
                val s = if (pressed && enabled) 0.96f else 1f
                scaleX = s; scaleY = s
                alpha = if (enabled) 1f else 0.5f
            }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        GlassPanel(
            shape = shape,
            tintColor = tintColor,
            tintAlpha = if (pressed) (tintAlpha + 0.12f).coerceAtMost(0.86f) else tintAlpha,
            shadowElevation = if (pressed) 2.dp else 5.dp,
            borderHighlightAlpha = if (pressed) 0.36f else 0.24f,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}
