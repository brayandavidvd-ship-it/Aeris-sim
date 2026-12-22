package com.example.world

import com.example.physics.AircraftType
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Snapshot inmutable y ligero de un avión de tráfico IA para dibujar en minimapa y mapa.
 */
data class TrafficMarker(
    val id: Int,
    val callsign: String,
    val x: Float,
    val z: Float,
    val headingDeg: Float,
    val altitudeM: Float
)

/**
 * Avión de tráfico aéreo civil/militar IA simulado a baja frecuencia en CPU.
 * Solo se renderiza en 3D cuando se encuentra dentro de renderCullRadiusM de la cámara.
 */
class TrafficPlane(
    val id: Int,
    val callsign: String,
    val aircraftType: AircraftType,
    var x: Float,
    var y: Float,
    var z: Float,
    var headingDeg: Float,
    val speedMs: Float,
    val cruiseAltM: Float,
    var originCode: String,
    var destCode: String,
    var progress: Float = 0f,
    var distTotalM: Float = 1000f,
    var visible3D: Boolean = false
)

/**
 * Sistema de tráfico aéreo en vivo (10 aviones IA) optimizado para móvil:
 * - Simula rutas continuas entre los 6 aeródromos del mapa a ~5 Hz (0 asignaciones por tick).
 * - El renderizador OpenGL ES 3.0 descarta estrictamente cualquier modelo fuera de ~9 km.
 */
class AirTrafficSystem(private val planeCount: Int = 10) {
    companion object {
        const val RENDER_CULL_RADIUS_M = 9000f
        const val RENDER_CULL_RADIUS_SQ = RENDER_CULL_RADIUS_M * RENDER_CULL_RADIUS_M
        private const val UPDATE_INTERVAL_SEC = 0.2f // 5 Hz
    }

    val planes: Array<TrafficPlane>
    private var updateAccum = 0f
    private val airfields get() = WorldAirfields.all

    init {
        val types = arrayOf(
            AircraftType.CESSNA,
            AircraftType.JET,
            AircraftType.TURBOPROP,
            AircraftType.SEAPLANE,
            AircraftType.JET,
            AircraftType.TURBOPROP,
            AircraftType.CESSNA,
            AircraftType.JET,
            AircraftType.FIGHTER,
            AircraftType.TURBOPROP
        )
        val speeds = floatArrayOf(58f, 148f, 112f, 68f, 155f, 118f, 62f, 140f, 195f, 108f)
        val cruiseAlts = floatArrayOf(420f, 920f, 680f, 360f, 1050f, 760f, 480f, 880f, 1180f, 620f)
        val callsigns = arrayOf(
            "AER-101", "AER-204", "SOL-312", "MAR-088", "AIR-450",
            "NRT-519", "CST-122", "VOL-640", "HAL-77", "ESM-305"
        )

        planes = Array(planeCount) { i ->
            val orig = airfields[i % airfields.size]
            val dest = airfields[(i * 2 + 1) % airfields.size].let {
                if (it.code == orig.code) airfields[(i + 1) % airfields.size] else it
            }
            val dx = dest.centerX - orig.centerX
            val dz = dest.centerZ - orig.centerZ
            val dist = sqrt(dx * dx + dz * dz).coerceAtLeast(500f)
            val startProgress = ((i * 0.17f) + 0.08f) % 0.85f
            val hdg = ((Math.toDegrees(atan2(dx.toDouble(), -dz.toDouble())).toFloat()) + 360f) % 360f
            val alt = cruiseAlts[i % cruiseAlts.size]
            TrafficPlane(
                id = i + 1,
                callsign = callsigns[i % callsigns.size],
                aircraftType = types[i % types.size],
                x = orig.centerX + dx * startProgress,
                y = alt,
                z = orig.centerZ + dz * startProgress,
                headingDeg = hdg,
                speedMs = speeds[i % speeds.size],
                cruiseAltM = alt,
                originCode = orig.code,
                destCode = dest.code,
                progress = startProgress,
                distTotalM = dist
            )
        }
    }

    /** Actualiza el tráfico a baja frecuencia (5 Hz) usando el tiempo simulado (respeta 1x/2x/3x). */
    fun update(dtSec: Float) {
        updateAccum += dtSec
        if (updateAccum < UPDATE_INTERVAL_SEC) return
        val step = updateAccum
        updateAccum = 0f
        stepImmediate(step)
    }

    /** Paso directo determinista (útil también en pruebas unitarias). */
    fun stepImmediate(dtSec: Float) {
        for (i in planes.indices) {
            val p = planes[i]
            val orig = WorldAirfields.byCode(p.originCode)
            val dest = WorldAirfields.byCode(p.destCode)
            p.progress += (p.speedMs * dtSec) / p.distTotalM

            if (p.progress >= 1f) {
                // Elegir nuevo aeródromo destino distinto al actual
                val nextOrig = dest
                val nextIdx = (airfields.indexOfFirst { it.code == nextOrig.code } + 1 + (p.id % 3)) % airfields.size
                val nextDest = airfields[nextIdx].let {
                    if (it.code == nextOrig.code) airfields[(nextIdx + 1) % airfields.size] else it
                }
                p.originCode = nextOrig.code
                p.destCode = nextDest.code
                val dx = nextDest.centerX - nextOrig.centerX
                val dz = nextDest.centerZ - nextOrig.centerZ
                p.distTotalM = sqrt(dx * dx + dz * dz).coerceAtLeast(500f)
                p.progress = 0.02f
                p.headingDeg = ((Math.toDegrees(atan2(dx.toDouble(), -dz.toDouble())).toFloat()) + 360f) % 360f
            }

            val o = WorldAirfields.byCode(p.originCode)
            val d = WorldAirfields.byCode(p.destCode)
            val t = p.progress.coerceIn(0f, 1f)
            // Separación lateral ligera por carril para evitar superposiciones frontales
            val dx = d.centerX - o.centerX
            val dz = d.centerZ - o.centerZ
            val invLen = 1f / p.distTotalM
            val sideOffset = ((p.id % 2) * 2 - 1) * 140f
            val px = -dz * invLen * sideOffset
            val pz = dx * invLen * sideOffset

            p.x = o.centerX + dx * t + px
            p.z = o.centerZ + dz * t + pz

            // Perfil suave de ascenso y descenso entre aeródromos
            val climb = (t / 0.14f).coerceIn(0f, 1f)
            val descent = ((1f - t) / 0.16f).coerceIn(0f, 1f)
            val profile = minOf(climb, descent)
            val groundRef = o.elevationM * (1f - t) + d.elevationM * t
            val safeAlt = groundRef + 95f + (p.cruiseAltM - groundRef) * profile
            p.y = safeAlt
            p.headingDeg = ((Math.toDegrees(atan2(dx.toDouble(), -dz.toDouble())).toFloat()) + 360f) % 360f
        }
    }

    /** Marca visibilidad 3D estricta por distancia a la cámara. */
    fun updateVisibility(camX: Float, camZ: Float): Int {
        var count = 0
        for (i in planes.indices) {
            val p = planes[i]
            val dx = p.x - camX
            val dz = p.z - camZ
            val vis = (dx * dx + dz * dz) <= RENDER_CULL_RADIUS_SQ
            p.visible3D = vis
            if (vis) count++
        }
        return count
    }

    fun buildMarkers(): List<TrafficMarker> = planes.map { p ->
        TrafficMarker(
            id = p.id,
            callsign = p.callsign,
            x = p.x,
            z = p.z,
            headingDeg = p.headingDeg,
            altitudeM = p.y
        )
    }

    fun directionVector(p: TrafficPlane): Pair<Float, Float> {
        val rad = Math.toRadians(p.headingDeg.toDouble())
        return sin(rad).toFloat() to -cos(rad).toFloat()
    }
}
