package com.example.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.physics.FlightState
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Textura de cabina 3D eficiente (1024×512 RGB_565, actualización dirty-flag a ~12 Hz):
 * - Carátula estática pre-renderizada en un Bitmap cacheado que solo se regenera al cambiar unidades (SI vs Imperial).
 * - Sincronizada con el ajuste de unidades: SI (km/h, m, m/s) o Imperial/Experto (KT, FT, FPM).
 * - En cada tick solo copia la base cacheada y repinta agujas, actitud, dígitos, barras de motor y LEDs.
 */
class CockpitInstrumentsTexture {
    companion object {
        const val TEX_WIDTH = 1024
        const val TEX_HEIGHT = 512
        const val MIN_UPDATE_INTERVAL_MS = 82L // ~12 Hz

        fun speedDisplayValue(airspeedMs: Float, useMetric: Boolean): Float =
            if (useMetric) airspeedMs * 3.6f else airspeedMs * 1.94384f

        fun speedUnitLabel(useMetric: Boolean): String = if (useMetric) "km/h" else "KT"

        fun altitudeDisplayValue(altM: Float, useMetric: Boolean): Float =
            if (useMetric) altM else altM * 3.28084f

        fun altitudeUnitLabel(useMetric: Boolean): String = if (useMetric) "m" else "FT"

        fun vsiDisplayValue(vsMs: Float, useMetric: Boolean): Float =
            if (useMetric) vsMs else vsMs * 196.85f

        fun vsiUnitLabel(useMetric: Boolean): String = if (useMetric) "m/s" else "FPM"
    }

    private val width = TEX_WIDTH
    private val height = TEX_HEIGHT
    private var baseFaceBitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
    private val baseCanvas = Canvas(baseFaceBitmap)
    private val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
    private val canvas = Canvas(bitmap)

    private var cachedMetricUnits: Boolean? = null
    private var textureId = 0
    private var lastUpdateMs = 0L
    private var dirtyFlag = true

    @Volatile var useMetricUnits: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                dirtyFlag = true
            }
        }

    // Coordenadas comunes del tablero 1024×512
    private val dialCy = 200f
    private val labelY = 330f
    private val iasCx = 108f
    private val horCx = 282f
    private val altCx = 456f
    private val hsiCx = 630f
    private val vsiCx = 860f
    private val vsiCy = 136f
    private val vsiR = 82f

    private val panelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            Color.parseColor("#18212C"),
            Color.parseColor("#0B1016"),
            Shader.TileMode.CLAMP
        )
    }
    private val screwPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4B5F75") }
    private val screwSlotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B2530")
        strokeWidth = 1.8f
    }
    private val dialBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#070B11") }
    private val innerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.argb(145, 0, 0, 0)
    }
    private val bezelHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
        color = Color.parseColor("#546B84")
    }
    private val bezelOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9f
        shader = LinearGradient(
            0f, 0f, 0f, 220f,
            Color.parseColor("#6B7F94"),
            Color.parseColor("#1E2A36"),
            Shader.TileMode.CLAMP
        )
    }
    private val glassSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DCE6F0")
        strokeWidth = 2.8f
        strokeCap = Paint.Cap.ROUND
    }
    private val minorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7D92A8")
        strokeWidth = 1.8f
    }
    private val scaleNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A4B8CC")
        textSize = 12f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    private val needleShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 0, 0, 0)
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E8F2FC")
        strokeWidth = 4.4f
        strokeCap = Paint.Cap.ROUND
    }
    private val blueNeedlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6499C9")
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4DA87A")
        strokeWidth = 4.2f
        strokeCap = Paint.Cap.ROUND
    }
    private val warnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D99B3D")
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6.5f
    }
    private val skyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#215D8C") }
    private val groundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5C432B") }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0A1017") }
    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#35475A")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EEF4FA")
        textSize = 23f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    private val smallMonoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD8E6")
        textSize = 16.5f
        textAlign = Paint.Align.LEFT
        typeface = Typeface.MONOSPACE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9FB4C8")
        textSize = 17f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8CA6BE")
        textSize = 15f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val lcdGreenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#57B889")
        textSize = 17f
        textAlign = Paint.Align.LEFT
        typeface = Typeface.MONOSPACE
    }
    private val lcdAmberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DFA54A")
        textSize = 16f
        textAlign = Paint.Align.LEFT
        typeface = Typeface.MONOSPACE
    }
    private val ledPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val copyPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val arcRect = RectF()
    private val clipPath = Path()
    private val glassPath = Path()

    fun initGl(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        textureId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        rebuildStaticBaseIfNeeded()
        canvas.drawBitmap(baseFaceBitmap, 0f, 0f, copyPaint)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        dirtyFlag = true
        return textureId
    }

    fun getTextureId(): Int = textureId

    fun markDirty() {
        dirtyFlag = true
    }

    fun updateIfNeeded(state: FlightState, nightFactor: Float = 0f, force: Boolean = false) {
        if (textureId == 0) return
        val now = System.currentTimeMillis()
        val unitChanged = cachedMetricUnits != useMetricUnits
        if (!force && !dirtyFlag && !unitChanged && now - lastUpdateMs < MIN_UPDATE_INTERVAL_MS) return
        lastUpdateMs = now
        dirtyFlag = false

        rebuildStaticBaseIfNeeded()

        val metric = cachedMetricUnits ?: true
        val speedVal = speedDisplayValue(state.airspeedMs, metric)
        val altVal = altitudeDisplayValue(state.position.y, metric)
        val vsiVal = vsiDisplayValue(state.verticalSpeedMs, metric)

        // Copiar la carátula estática cacheada (costo mínimo) y solo repintar partes vivas
        canvas.drawBitmap(baseFaceBitmap, 0f, 0f, copyPaint)

        drawAirspeedDynamic(iasCx, dialCy, 78f, speedVal, metric)
        drawHorizonDynamic(horCx, dialCy, 82f, state.pitchDeg, state.rollDeg)
        drawAltimeterDynamic(altCx, dialCy, 78f, altVal, metric)
        drawHsiDynamic(hsiCx, dialCy, 78f, state.headingDeg)
        drawVsiDynamic(vsiCx, vsiCy, vsiR, vsiVal, metric)
        drawAnnunciatorStrip(24f, 368f, 688f, 114f, state)
        drawEngineClusterDynamic(734f, 240f, 266f, 122f, state.rpmNorm, state.fuelRatio, state.engineTempC)
        drawRadioStackDynamic(734f, 374f, 266f, 108f, state)

        // Atenuación / tono nocturno cálido muy suave
        if (nightFactor > 0.1f) {
            fillPaint.color = Color.argb((nightFactor * 36f).roundToInt(), 12, 24, 42)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        }

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, bitmap)
    }

    private fun rebuildStaticBaseIfNeeded() {
        val metric = useMetricUnits
        if (cachedMetricUnits == metric) return
        cachedMetricUnits = metric

        baseCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), panelBgPaint)
        bezelHighlight.strokeWidth = 6f
        baseCanvas.drawLine(0f, 3f, width.toFloat(), 3f, bezelHighlight)
        bezelHighlight.strokeWidth = 2.4f

        // Tornillos de montaje
        drawScrew(baseCanvas, 20f, 20f)
        drawScrew(baseCanvas, width - 20f, 20f)
        drawScrew(baseCanvas, 20f, height - 20f)
        drawScrew(baseCanvas, width - 20f, height - 20f)
        drawScrew(baseCanvas, 540f, 20f)
        drawScrew(baseCanvas, 728f, 20f)

        // ─── VELOCÍMETRO ESTÁTICO ───
        drawBezelStatic(baseCanvas, iasCx, dialCy, 78f)
        arcRect.set(iasCx - 66f, dialCy - 66f, iasCx + 66f, dialCy + 66f)
        arcPaint.color = Color.parseColor("#2B7A54")
        baseCanvas.drawArc(arcRect, 135f + 270f * 0.22f, 270f * 0.50f, false, arcPaint)
        arcPaint.color = Color.parseColor("#B57C28")
        baseCanvas.drawArc(arcRect, 135f + 270f * 0.72f, 270f * 0.16f, false, arcPaint)
        arcPaint.color = Color.parseColor("#A63333")
        baseCanvas.drawArc(arcRect, 135f + 270f * 0.88f, 270f * 0.12f, false, arcPaint)
        val maxSpdScale = if (metric) 500f else 260f
        for (i in 0..20) {
            val ang = Math.toRadians(135.0 + i * 13.5)
            val isMajor = i % 2 == 0
            val len = if (isMajor) 14f else 8f
            baseCanvas.drawLine(
                iasCx + cos(ang).toFloat() * (72f - len),
                dialCy + sin(ang).toFloat() * (72f - len),
                iasCx + cos(ang).toFloat() * 72f,
                dialCy + sin(ang).toFloat() * 72f,
                if (isMajor) tickPaint else minorTickPaint
            )
            if (i % 4 == 0) {
                val nVal = ((i / 20f) * maxSpdScale).roundToInt().toString()
                baseCanvas.drawText(
                    nVal,
                    iasCx + cos(ang).toFloat() * 46f,
                    dialCy + sin(ang).toFloat() * 46f + 4f,
                    scaleNumPaint
                )
            }
        }
        baseCanvas.drawText(speedUnitLabel(metric), iasCx, dialCy - 18f, unitPaint)
        baseCanvas.drawText("VELOCIDAD", iasCx, labelY, labelPaint)

        // ─── HORIZONTE ESTÁTICO ───
        baseCanvas.drawCircle(horCx, dialCy, 82f, dialBg)
        baseCanvas.drawText("HORIZONTE", horCx, labelY, labelPaint)

        // ─── ALTÍMETRO ESTÁTICO ───
        drawBezelStatic(baseCanvas, altCx, dialCy, 78f)
        for (i in 0..19) {
            val ang = Math.toRadians(-90.0 + i * 18.0)
            val isMajor = i % 2 == 0
            val len = if (isMajor) 14f else 8f
            baseCanvas.drawLine(
                altCx + cos(ang).toFloat() * (72f - len),
                dialCy + sin(ang).toFloat() * (72f - len),
                altCx + cos(ang).toFloat() * 72f,
                dialCy + sin(ang).toFloat() * 72f,
                if (isMajor) tickPaint else minorTickPaint
            )
            if (isMajor) {
                val num = (i / 2).toString()
                baseCanvas.drawText(
                    num,
                    altCx + cos(ang).toFloat() * 48f,
                    dialCy + sin(ang).toFloat() * 48f + 4f,
                    scaleNumPaint
                )
            }
        }
        baseCanvas.drawText(altitudeUnitLabel(metric), altCx, dialCy - 18f, unitPaint)
        baseCanvas.drawText("ALTÍMETRO", altCx, labelY, labelPaint)

        // ─── HSI ESTÁTICO ───
        drawBezelStatic(baseCanvas, hsiCx, dialCy, 78f)
        baseCanvas.drawText("HSI", hsiCx, labelY, labelPaint)

        // ─── VSI ESTÁTICO ───
        drawBezelStatic(baseCanvas, vsiCx, vsiCy, vsiR)
        for (i in -4..4) {
            val ang = Math.toRadians(180.0 - (i / 4.0) * 120.0)
            baseCanvas.drawLine(
                vsiCx + cos(ang).toFloat() * (vsiR - 14f),
                vsiCy + sin(ang).toFloat() * (vsiR - 14f),
                vsiCx + cos(ang).toFloat() * (vsiR - 6f),
                vsiCy + sin(ang).toFloat() * (vsiR - 6f),
                if (i == 0) tickPaint else minorTickPaint
            )
        }
        baseCanvas.drawText(vsiUnitLabel(metric), vsiCx, vsiCy - 18f, unitPaint)
        baseCanvas.drawText("VARIÓMETRO", vsiCx, vsiCy + vsiR + 22f, labelPaint)

        // ─── TARJETAS DE MOTOR, ANUNCIADORES Y RADIO ───
        drawCardStatic(baseCanvas, 24f, 368f, 688f, 114f)
        drawCardStatic(baseCanvas, 734f, 240f, 266f, 122f)
        drawCardStatic(baseCanvas, 734f, 374f, 266f, 108f)

        // Bandas de referencia estáticas de barras motor
        drawZonedTrackStatic(baseCanvas, 748f, 274f, 238f, 0.72f, 0.90f, false)
        drawZonedTrackStatic(baseCanvas, 748f, 310f, 238f, 0.25f, 0.12f, true)
        drawZonedTrackStatic(baseCanvas, 748f, 346f, 238f, 0.65f, 0.82f, false)
    }

    private fun drawScrew(target: Canvas, cx: Float, cy: Float) {
        target.drawCircle(cx, cy, 4.8f, screwPaint)
        target.drawLine(cx - 3f, cy - 2f, cx + 3f, cy + 2f, screwSlotPaint)
    }

    private fun drawCardStatic(target: Canvas, x: Float, y: Float, w: Float, h: Float) {
        arcRect.set(x, y, x + w, y + h)
        target.drawRoundRect(arcRect, 14f, 14f, cardPaint)
        target.drawRoundRect(arcRect, 14f, 14f, cardBorderPaint)
    }

    private fun drawBezelStatic(target: Canvas, cx: Float, cy: Float, r: Float) {
        target.drawCircle(cx, cy, r, dialBg)
        target.drawCircle(cx, cy, r - 3f, innerShadowPaint)
        target.drawCircle(cx, cy, r, bezelOuter)
        arcRect.set(cx - r, cy - r, cx + r, cy + r)
        target.drawArc(arcRect, 185f, 120f, false, bezelHighlight)
    }

    private fun drawGlassSheen(cx: Float, cy: Float, r: Float) {
        glassPath.reset()
        glassPath.addCircle(cx, cy, r - 4f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(glassPath)
        glassSheenPaint.shader = LinearGradient(
            cx - r, cy - r, cx + r * 0.35f, cy + r * 0.35f,
            Color.argb(30, 255, 255, 255),
            Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r - 4f, glassSheenPaint)
        canvas.restore()
    }

    private fun drawAirspeedDynamic(cx: Float, cy: Float, r: Float, speedVal: Float, metric: Boolean) {
        val maxScale = if (metric) 500f else 260f
        val norm = (speedVal / maxScale).coerceIn(0f, 1f)
        val nAng = Math.toRadians(135.0 + norm * 270.0)
        val nx = cx + cos(nAng).toFloat() * (r - 17f)
        val ny = cy + sin(nAng).toFloat() * (r - 17f)
        canvas.drawLine(cx + 2f, cy + 3f, nx + 2f, ny + 3f, needleShadowPaint)
        canvas.drawLine(cx, cy, nx, ny, blueNeedlePaint)
        canvas.drawCircle(cx, cy, 6.5f, accentPaint)
        canvas.drawText(speedVal.roundToInt().toString(), cx, cy + 40f, textPaint)
        drawGlassSheen(cx, cy, r)
    }

    private fun drawAltimeterDynamic(cx: Float, cy: Float, r: Float, altVal: Float, metric: Boolean) {
        val majorSpan = if (metric) 5000f else 10000f
        val minorSpan = if (metric) 500f else 1000f
        val norm = (((altVal % majorSpan) + majorSpan) % majorSpan) / majorSpan
        val normFine = (((altVal % minorSpan) + minorSpan) % minorSpan) / minorSpan

        val aShort = Math.toRadians(-90.0 + norm * 360.0)
        val sx = cx + cos(aShort).toFloat() * (r - 31f)
        val sy = cy + sin(aShort).toFloat() * (r - 31f)
        canvas.drawLine(cx + 2f, cy + 3f, sx + 2f, sy + 3f, needleShadowPaint)
        canvas.drawLine(cx, cy, sx, sy, warnPaint)

        val aLong = Math.toRadians(-90.0 + normFine * 360.0)
        val lx = cx + cos(aLong).toFloat() * (r - 16f)
        val ly = cy + sin(aLong).toFloat() * (r - 16f)
        canvas.drawLine(cx + 2f, cy + 3f, lx + 2f, ly + 3f, needleShadowPaint)
        canvas.drawLine(cx, cy, lx, ly, needlePaint)

        canvas.drawCircle(cx, cy, 6.5f, screwPaint)
        canvas.drawText(altVal.roundToInt().toString(), cx, cy + 40f, textPaint)
        drawGlassSheen(cx, cy, r)
    }

    private fun drawHorizonDynamic(cx: Float, cy: Float, r: Float, pitchDeg: Float, rollDeg: Float) {
        canvas.save()
        clipPath.reset()
        clipPath.addCircle(cx, cy, r - 4f, Path.Direction.CW)
        canvas.clipPath(clipPath)
        canvas.translate(cx, cy)
        canvas.rotate(-rollDeg)
        val pitchOffset = (pitchDeg * 2.0f).coerceIn(-r, r)
        canvas.drawRect(-r * 2f, -r * 2f, r * 2f, pitchOffset, skyPaint)
        canvas.drawRect(-r * 2f, pitchOffset, r * 2f, r * 2f, groundPaint)
        canvas.drawLine(-r * 2f, pitchOffset, r * 2f, pitchOffset, tickPaint)

        for (p in intArrayOf(-20, -10, 10, 20)) {
            val py = pitchOffset - p * 2.0f
            val halfW = if (p % 20 == 0) 24f else 15f
            canvas.drawLine(-halfW, py, halfW, py, minorTickPaint)
        }
        canvas.restore()

        for (deg in intArrayOf(-45, -30, -15, 0, 15, 30, 45)) {
            val ang = Math.toRadians(-90.0 + deg)
            val len = if (deg == 0 || deg == -30 || deg == 30) 11f else 7f
            canvas.drawLine(
                cx + cos(ang).toFloat() * (r - 5f - len),
                cy + sin(ang).toFloat() * (r - 5f - len),
                cx + cos(ang).toFloat() * (r - 5f),
                cy + sin(ang).toFloat() * (r - 5f),
                tickPaint
            )
        }
        canvas.drawLine(cx - 42f, cy, cx - 12f, cy, warnPaint)
        canvas.drawLine(cx + 12f, cy, cx + 42f, cy, warnPaint)
        canvas.drawCircle(cx, cy, 4f, warnPaint)
        canvas.drawCircle(cx, cy, r, bezelOuter)
        arcRect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(arcRect, 185f, 120f, false, bezelHighlight)
        drawGlassSheen(cx, cy, r)
    }

    private fun drawHsiDynamic(cx: Float, cy: Float, r: Float, headingDeg: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(-headingDeg)
        for (i in 0 until 12) {
            val ang = Math.toRadians(i * 30.0 - 90.0)
            val isCard = i % 3 == 0
            val len = if (isCard) 12f else 8f
            canvas.drawLine(
                cos(ang).toFloat() * (r - 6f - len),
                sin(ang).toFloat() * (r - 6f - len),
                cos(ang).toFloat() * (r - 6f),
                sin(ang).toFloat() * (r - 6f),
                if (isCard) tickPaint else minorTickPaint
            )
        }
        val labels = arrayOf("N", "E", "S", "O")
        for (i in 0 until 4) {
            val ang = Math.toRadians(i * 90.0 - 90.0)
            canvas.drawText(labels[i], cos(ang).toFloat() * (r - 28f), sin(ang).toFloat() * (r - 28f) + 7f, textPaint)
        }
        canvas.restore()
        canvas.drawLine(cx, cy - r + 2f, cx, cy - r + 18f, accentPaint)
        canvas.drawLine(cx - 10f, cy + 2f, cx + 10f, cy + 2f, warnPaint)
        canvas.drawLine(cx, cy - 8f, cx, cy + 12f, warnPaint)
        canvas.drawText("${headingDeg.roundToInt()}°", cx, cy + 38f, textPaint)
        drawGlassSheen(cx, cy, r)
    }

    private fun drawVsiDynamic(cx: Float, cy: Float, r: Float, vsiVal: Float, metric: Boolean) {
        val maxVsi = if (metric) 12f else 2000f
        val norm = (vsiVal / maxVsi).coerceIn(-1f, 1f)
        val ang = Math.toRadians(180.0 - norm * 120.0)
        val nx = cx + cos(ang).toFloat() * (r - 15f)
        val ny = cy + sin(ang).toFloat() * (r - 15f)
        canvas.drawLine(cx + 2f, cy + 2.5f, nx + 2f, ny + 2.5f, needleShadowPaint)
        canvas.drawLine(cx, cy, nx, ny, accentPaint)
        canvas.drawCircle(cx, cy, 5.5f, screwPaint)
        val txt = if (metric) {
            String.format("%+.1f", vsiVal)
        } else {
            vsiVal.roundToInt().toString()
        }
        canvas.drawText(txt, cx, cy + 32f, textPaint)
        drawGlassSheen(cx, cy, r)
    }

    private fun drawZonedTrackStatic(
        target: Canvas,
        x: Float, y: Float, w: Float,
        amberAt: Float, redAt: Float, invertLowBad: Boolean
    ) {
        val barH = 8f
        if (invertLowBad) {
            fillPaint.color = Color.parseColor("#6B2222")
            target.drawRect(x, y, x + w * redAt, y + barH, fillPaint)
            fillPaint.color = Color.parseColor("#6D4A1E")
            target.drawRect(x + w * redAt, y, x + w * amberAt, y + barH, fillPaint)
            fillPaint.color = Color.parseColor("#1B4D36")
            target.drawRect(x + w * amberAt, y, x + w, y + barH, fillPaint)
        } else {
            fillPaint.color = Color.parseColor("#1B4D36")
            target.drawRect(x, y, x + w * amberAt, y + barH, fillPaint)
            fillPaint.color = Color.parseColor("#6D4A1E")
            target.drawRect(x + w * amberAt, y, x + w * redAt, y + barH, fillPaint)
            fillPaint.color = Color.parseColor("#6B2222")
            target.drawRect(x + w * redAt, y, x + w, y + barH, fillPaint)
        }
    }

    private fun drawEngineClusterDynamic(x: Float, y: Float, w: Float, h: Float, rpm: Float, fuel: Float, tempC: Float) {
        drawZonedBarValue(x + 14f, y + 34f, w - 28f, "RPM ${(rpm * 100f).roundToInt()}%", rpm, 0.72f, 0.90f, false)
        drawZonedBarValue(x + 14f, y + 70f, w - 28f, "COMB ${(fuel * 100f).roundToInt()}%", fuel, 0.25f, 0.12f, true)
        drawZonedBarValue(
            x + 14f, y + 106f, w - 28f,
            "TEMP ${tempC.roundToInt()}°C",
            ((tempC - 20f) / 360f).coerceIn(0f, 1f),
            0.65f, 0.82f, false
        )
    }

    private fun drawZonedBarValue(
        x: Float, barY: Float, w: Float,
        title: String, value: Float,
        amberAt: Float, redAt: Float, invertLowBad: Boolean
    ) {
        val oldAlign = labelPaint.textAlign
        val oldSize = labelPaint.textSize
        labelPaint.textAlign = Paint.Align.LEFT
        labelPaint.textSize = 14f
        canvas.drawText(title, x, barY - 7f, labelPaint)
        labelPaint.textSize = oldSize
        labelPaint.textAlign = oldAlign

        val v = value.coerceIn(0f, 1f)
        fillPaint.color = when {
            invertLowBad && v < redAt -> Color.parseColor("#D15454")
            invertLowBad && v < amberAt -> Color.parseColor("#D99B3D")
            !invertLowBad && v > redAt -> Color.parseColor("#D15454")
            !invertLowBad && v > amberAt -> Color.parseColor("#D99B3D")
            else -> Color.parseColor("#4DA87A")
        }
        canvas.drawRect(x, barY + 1f, x + w * v, barY + 7f, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawRect(x + w * v - 1.5f, barY - 2f, x + w * v + 1.5f, barY + 10f, fillPaint)
    }

    private fun drawAnnunciatorStrip(x: Float, y: Float, w: Float, h: Float, state: FlightState) {
        val items = arrayOf(
            Triple("MAST", true, Color.parseColor("#4DA87A")),
            Triple("AVION", true, Color.parseColor("#6499C9")),
            Triple("NAV", state.lightsOn, Color.parseColor("#4DA87A")),
            Triple("STRB", state.lightsOn, Color.parseColor("#DCE6F0")),
            Triple("LAND", state.lightsOn, Color.parseColor("#DFA54A")),
            Triple("PA", state.autopilotEnabled, Color.parseColor("#6499C9")),
            Triple("TREN", state.gearPosition > 0.5f, Color.parseColor("#4DA87A")),
            Triple("FLAP", state.flaps > 0.08f, Color.parseColor("#D99B3D")),
            Triple("COMB", state.fuelRatio < 0.20f, Color.parseColor("#D15454"))
        )
        val cellW = (w - 24f) / items.size
        val oldSize = labelPaint.textSize
        val oldColor = labelPaint.color
        labelPaint.textSize = 14f
        for (i in items.indices) {
            val (txt, on, colorOn) = items[i]
            val cx = x + 12f + i * cellW + cellW * 0.5f
            ledPaint.color = if (on) colorOn else Color.parseColor("#243140")
            canvas.drawCircle(cx, y + 40f, 9f, ledPaint)
            if (on) {
                ledPaint.color = Color.argb(60, Color.red(colorOn), Color.green(colorOn), Color.blue(colorOn))
                canvas.drawCircle(cx, y + 40f, 15f, ledPaint)
            }
            labelPaint.color = if (on) Color.parseColor("#E2EBF4") else Color.parseColor("#64748B")
            canvas.drawText(txt, cx, y + 82f, labelPaint)
        }
        labelPaint.textSize = oldSize
        labelPaint.color = oldColor
    }

    private fun drawRadioStackDynamic(x: Float, y: Float, w: Float, h: Float, state: FlightState) {
        canvas.drawText("COM1 118.40", x + 14f, y + 38f, lcdGreenPaint)
        canvas.drawText("NAV1 110.90", x + 14f, y + 76f, smallMonoPaint)
        val apMode = if (state.autopilotEnabled) "PA ON" else "PA OFF"
        val xpdr = "XPDR 1200"
        canvas.drawText(apMode, x + 150f, y + 38f, if (state.autopilotEnabled) lcdGreenPaint else lcdAmberPaint)
        canvas.drawText(xpdr, x + 150f, y + 76f, lcdAmberPaint)
    }
}
