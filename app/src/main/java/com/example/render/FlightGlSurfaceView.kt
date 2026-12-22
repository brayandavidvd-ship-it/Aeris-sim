package com.example.render

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.KeyEvent
import android.view.MotionEvent
import com.example.input.ExternalInputHandler
import kotlin.math.abs

/**
 * GLSurfaceView dedicado con contexto OpenGL ES 3.0 y manejo de gestos orbitales,
 * pausa de auto-rotación en Hangar, toque para acercar paneles en cabina 3D,
 * gamepad Bluetooth y teclado/ratón.
 */
@SuppressLint("ViewConstructor")
class FlightGlSurfaceView(
    context: Context,
    private val renderer: FlightRenderer,
    private val externalInput: ExternalInputHandler,
    private val onCockpitFocusChanged: ((CockpitFocusZone) -> Unit)? = null
) : GLSurfaceView(context) {

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var downTouchX = 0f
    private var downTouchY = 0f
    private var downTimeMs = 0L

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 24, 0)
        preserveEGLContextOnPause = true
        isFocusable = true
        isFocusableInTouchMode = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val inCockpit = renderer.cameraMode == CameraMode.COCKPIT && !renderer.isMenuBackground
        val inCinematic = (renderer.cinematicLanding?.active == true || renderer.cinematicTakeoff?.active == true) && !renderer.isMenuBackground
        val canOrbit = !inCinematic && (renderer.cameraMode == CameraMode.ORBIT || renderer.isHangarView)

        if (inCockpit && !inCinematic) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downTouchX = event.x
                    downTouchY = event.y
                    downTimeMs = event.eventTime
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(event.x - downTouchX)
                    val dy = abs(event.y - downTouchY)
                    val dt = event.eventTime - downTimeMs
                    if (!renderer.isCockpitFocusAnimating() &&
                        dx < 32f && dy < 32f && dt < 320L && width > 0 && height > 0
                    ) {
                        val u = event.x / width.toFloat()
                        val v = event.y / height.toFloat()
                        val current = renderer.cockpitFocusZone
                        val nextZone = when {
                            current != CockpitFocusZone.PILOT -> CockpitFocusZone.PILOT
                            v < 0.28f && u in 0.25f..0.75f -> CockpitFocusZone.OVERHEAD
                            v > 0.45f && u in 0.18f..0.58f -> CockpitFocusZone.INSTRUMENTS
                            v in 0.42f..0.70f && u in 0.58f..0.84f -> CockpitFocusZone.ENGINE
                            v > 0.70f && u in 0.58f..0.84f -> CockpitFocusZone.RADIO
                            else -> CockpitFocusZone.PILOT
                        }
                        if (nextZone != current) {
                            renderer.setCockpitFocusZone(nextZone)
                            onCockpitFocusChanged?.invoke(nextZone)
                        }
                        return true
                    }
                }
            }
            return super.onTouchEvent(event)
        }

        if (!canOrbit) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                if (renderer.isHangarView) {
                    renderer.isUserDraggingHangar = true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                lastTouchX = event.x
                lastTouchY = event.y
                renderer.orbitYawRad -= dx * 0.008f
                renderer.orbitPitchRad = (renderer.orbitPitchRad + dy * 0.006f).coerceIn(0.02f, 1.32f)
                if (renderer.isHangarView) {
                    renderer.isUserDraggingHangar = true
                    renderer.hangarLastDragMs = System.currentTimeMillis()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (renderer.isHangarView) {
                    renderer.isUserDraggingHangar = false
                    renderer.hangarLastDragMs = System.currentTimeMillis()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (externalInput.handleMotionEvent(event)) return true
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (externalInput.handleKeyDown(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (externalInput.handleKeyUp(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }
}
