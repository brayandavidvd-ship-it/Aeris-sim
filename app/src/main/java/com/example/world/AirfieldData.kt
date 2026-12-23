package com.example.world

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Definición de aeródromo con pista asfaltada, luces PAPI, luces de aproximación,
 * torre de control y puntos de referencia procedurales (hangar, terminal, manga de viento).
 */
data class Airfield(
    val code: String,
    val name: String,
    val regionLabel: String,
    val centerX: Float,
    val centerZ: Float,
    val elevationM: Float,
    val headingDeg: Float,     // Rumbo de la pista (0 = Norte -Z)
    val lengthM: Float,
    val widthM: Float,
    val shortName: String = name,
    val biomeLabel: String = regionLabel
) {
    val headingRad: Float = Math.toRadians(headingDeg.toDouble()).toFloat()
    val forwardX: Float = sin(headingRad)
    val forwardZ: Float = -cos(headingRad)
    val rightX: Float = cos(headingRad)
    val rightZ: Float = sin(headingRad)
    val towerX: Float = centerX + rightX * (widthM * 0.5f + 115f)
    val towerZ: Float = centerZ + rightZ * (widthM * 0.5f + 115f)
    val terminalX: Float = centerX + rightX * (widthM * 0.5f + 190f)
    val terminalZ: Float = centerZ + rightZ * (widthM * 0.5f + 190f)

    /** Posición inicial en cabecera Sur de la pista mirando en sentido forward. */
    fun takeoffSpawnX(): Float = centerX - forwardX * (lengthM * 0.42f)
    fun takeoffSpawnZ(): Float = centerZ - forwardZ * (lengthM * 0.42f)

    /** Punto de estacionamiento civil frente al puente de abordaje (jetway) de la terminal. */
    fun jetwayParkX(): Float = terminalX - rightX * 42f
    fun jetwayParkZ(): Float = terminalZ - rightZ * 42f

    /** Plataforma militar apartada de la terminal para cazas de combate. */
    fun militaryBayX(): Float = centerX - rightX * (widthM * 0.5f + 112f) - forwardX * (lengthM * 0.14f)
    fun militaryBayZ(): Float = centerZ - rightZ * (widthM * 0.5f + 112f) - forwardZ * (lengthM * 0.14f)
}

/** Punto de referencia procedural renderizado alrededor de los aeródromos y costa. */
enum class LandmarkKind { HANGAR, TERMINAL, HOUSE, LIGHTHOUSE, WINDMILL, BRIDGE }

data class WorldLandmark(
    val kind: LandmarkKind,
    val x: Float,
    val z: Float,
    val yawDeg: Float,
    val scale: Float = 1f
)

/** Aro luminoso para el modo Carrera por Aros. */
data class RaceRing(
    val index: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val radiusM: Float,
    val yawRad: Float
)

/** Waypoint de navegación mostrado en minimapa, HUD, mapa táctico y radio ATC. */
data class Waypoint(
    val id: String,
    val label: String,
    val shortLabel: String,
    val x: Float,
    val z: Float,
    val kind: WaypointKind
)

enum class WaypointKind { AIRFIELD, PEAK, BAY, CANYON, LIGHTHOUSE, BRIDGE }

object WorldAirfields {
    // 1. Costa Sur — Aeropuerto internacional costero (2400 × 45 m)
    val costaSur = Airfield(
        code = "SCSC",
        name = "Costa Sur",
        regionLabel = "Puerto y metrópolis",
        centerX = 0f,
        centerZ = 0f,
        elevationM = 16f,
        headingDeg = 0f,
        lengthM = 2400f,
        widthM = 45f,
        shortName = "Costa Sur",
        biomeLabel = "Costa y puerto"
    )

    // 2. Sierra Norte — Pista en valle alpino (1950 × 45 m, ~8.0 km al Noreste)
    val sierraNorte = Airfield(
        code = "SSSN",
        name = "Sierra Norte",
        regionLabel = "Valle alpino",
        centerX = 2800f,
        centerZ = -7494f,
        elevationM = 92f,
        headingDeg = 35f,
        lengthM = 1950f,
        widthM = 45f,
        shortName = "Sierra Norte",
        biomeLabel = "Sierra alpina"
    )

    // 3. Lago Esmeralda — Zona de lagos, puentes e islas (2100 × 45 m)
    val lagoEsmeralda = Airfield(
        code = "SSLE",
        name = "Lago Esmeralda",
        regionLabel = "Lagos e islas",
        centerX = -12400f,
        centerZ = -17200f,
        elevationM = 28f,
        headingDeg = 120f,
        lengthM = 2100f,
        widthM = 45f,
        shortName = "Lago Esmeralda",
        biomeLabel = "Lagos y puentes"
    )

    // 4. Meseta Este — Cañón árido y aeropuerto pesado (2600 × 45 m)
    val mesetaEste = Airfield(
        code = "SSME",
        name = "Meseta Este",
        regionLabel = "Cañón árido",
        centerX = 22500f,
        centerZ = -7600f,
        elevationM = 148f,
        headingDeg = 270f,
        lengthM = 2600f,
        widthM = 45f,
        shortName = "Meseta Este",
        biomeLabel = "Meseta y cañón"
    )

    // 5. Bahía Azul — Puerto costero al Suroeste (1850 × 45 m)
    val bahiaAzul = Airfield(
        code = "SSBA",
        name = "Bahía Azul",
        regionLabel = "Bahía y muelle",
        centerX = -4800f,
        centerZ = 2600f,
        elevationM = 12f,
        headingDeg = 18f,
        lengthM = 1850f,
        widthM = 45f,
        shortName = "Bahía Azul",
        biomeLabel = "Península costera"
    )

    // 6. Paso del Volcán — Altiplano norte (2200 × 45 m)
    val pasoVolcan = Airfield(
        code = "SSPV",
        name = "Paso del Volcán",
        regionLabel = "Altiplano norte",
        centerX = 11800f,
        centerZ = -18800f,
        elevationM = 186f,
        headingDeg = 305f,
        lengthM = 2200f,
        widthM = 45f,
        shortName = "Volcán",
        biomeLabel = "Altiplano rocoso"
    )

    val all: List<Airfield> = listOf(
        costaSur,
        sierraNorte,
        bahiaAzul,
        lagoEsmeralda,
        mesetaEste,
        pasoVolcan
    )

    /** Puntos de referencia con nombres idénticos en minimapa, mapa y radio ATC. */
    val waypoints: List<Waypoint> = listOf(
        Waypoint("SCSC", "Costa Sur", "Puerto", costaSur.centerX, costaSur.centerZ, WaypointKind.AIRFIELD),
        Waypoint("SSSN", "Sierra Norte", "Sierra", sierraNorte.centerX, sierraNorte.centerZ, WaypointKind.AIRFIELD),
        Waypoint("SSBA", "Bahía Azul", "Bahía", bahiaAzul.centerX, bahiaAzul.centerZ, WaypointKind.AIRFIELD),
        Waypoint("SSLE", "Lago Esmeralda", "Lago", lagoEsmeralda.centerX, lagoEsmeralda.centerZ, WaypointKind.AIRFIELD),
        Waypoint("SSME", "Meseta Este", "Meseta", mesetaEste.centerX, mesetaEste.centerZ, WaypointKind.AIRFIELD),
        Waypoint("SSPV", "Paso del Volcán", "Volcán", pasoVolcan.centerX, pasoVolcan.centerZ, WaypointKind.AIRFIELD),
        Waypoint("FARO", "Faro Sur", "Faro", -1120f, 380f, WaypointKind.LIGHTHOUSE),
        Waypoint("BRIDGE", "Puente Esmeralda", "Puente", -13450f, -16350f, WaypointKind.BRIDGE),
        Waypoint("BAY", "Bahía Esmeralda", "Islas", -2400f, -2600f, WaypointKind.BAY),
        Waypoint("PEAK", "Pico Nevado", "Pico", 4200f, -3800f, WaypointKind.PEAK),
        Waypoint("CANYON", "Gran Cañón", "Cañón", 17200f, -6400f, WaypointKind.CANYON)
    )

    /** Puntos de referencia procedurales distribuidos en los 6 aeródromos y costa. */
    val landmarks: List<WorldLandmark> = buildList {
        for (af in all) {
            // Hangares y terminal alineados al lado derecho de la plataforma
            val side = af.widthM * 0.5f + 78f
            add(WorldLandmark(LandmarkKind.TERMINAL, af.centerX + af.rightX * side, af.centerZ + af.rightZ * side, af.headingDeg))
            add(WorldLandmark(LandmarkKind.HANGAR, af.centerX + af.rightX * side + af.forwardX * 140f, af.centerZ + af.rightZ * side + af.forwardZ * 140f, af.headingDeg))
            add(WorldLandmark(LandmarkKind.HANGAR, af.centerX + af.rightX * side - af.forwardX * 140f, af.centerZ + af.rightZ * side - af.forwardZ * 140f, af.headingDeg))

            // Pequeña agrupación de casas cercanas (poblado rural / portuario)
            val vx = af.centerX + af.rightX * (side + 170f)
            val vz = af.centerZ + af.rightZ * (side + 170f)
            for (h in 0 until 6) {
                val ox = ((h % 3) - 1) * 52f
                val oz = ((h / 3) - 0.5f) * 60f
                add(
                    WorldLandmark(
                        LandmarkKind.HOUSE,
                        vx + af.rightX * ox + af.forwardX * oz,
                        vz + af.rightZ * ox + af.forwardZ * oz,
                        af.headingDeg + (h * 11f),
                        0.9f + (h % 3) * 0.12f
                    )
                )
            }
        }
        // Faros costeros
        add(WorldLandmark(LandmarkKind.LIGHTHOUSE, -1120f, 380f, 0f, 1.1f))
        add(WorldLandmark(LandmarkKind.LIGHTHOUSE, -1380f, -2100f, 0f, 1.0f))
        add(WorldLandmark(LandmarkKind.LIGHTHOUSE, -13950f, -15800f, 0f, 1.05f))
        add(WorldLandmark(LandmarkKind.LIGHTHOUSE, -5450f, 2950f, 0f, 1.08f))

        // Molinos de viento en colinas, meseta y altiplano norte
        val mills = listOf(
            620f to -860f, 760f to -760f, 890f to -640f,
            21500f to -6900f, 21700f to -6800f, 21900f to -6700f,
            -11400f to -16500f, -11200f to -16400f,
            10600f to -17900f, 10850f to -17820f
        )
        for ((mx, mz) in mills) {
            add(WorldLandmark(LandmarkKind.WINDMILL, mx, mz, 30f, 1f))
        }

        // Puentes panorámicos sobre Lago Esmeralda y Bahía Azul
        add(WorldLandmark(LandmarkKind.BRIDGE, -13450f, -16350f, 45f, 1.0f))
        add(WorldLandmark(LandmarkKind.BRIDGE, -3600f, 1850f, 110f, 0.92f))
    }

    /** Ruta de 10 aros aéreos desde Costa Sur hasta Sierra Norte, siempre sobre el terreno. */
    val raceRings: List<RaceRing> by lazy {
        listOf(
            RaceRing(0, 0f, 110f, -1250f, 44f, 0f),
            RaceRing(1, 220f, 170f, -1950f, 42f, -0.22f),
            RaceRing(2, 620f, 230f, -2700f, 40f, -0.36f),
            RaceRing(3, 1100f, 290f, -3500f, 40f, -0.38f),
            RaceRing(4, 1520f, 340f, -4300f, 38f, -0.28f),
            RaceRing(5, 1900f, 310f, -5050f, 38f, -0.34f),
            RaceRing(6, 2150f, 270f, -5700f, 38f, -0.24f),
            RaceRing(7, 2380f, 230f, -6250f, 40f, -0.45f),
            RaceRing(8, 2560f, 185f, -6720f, 42f, -0.58f),
            RaceRing(9, 2730f, 145f, -7150f, 45f, -0.60f)
        ).map { ring ->
            val minSafeY = WorldTerrainSampler.getSafeSurfaceHeight(ring.x, ring.z) + ring.radiusM + 45f
            ring.copy(y = max(ring.y, minSafeY))
        }
    }

    fun byCode(code: String): Airfield = all.find { it.code == code } ?: costaSur

    fun bearingDeg(fromX: Double, fromZ: Double, toX: Double, toZ: Double): Float {
        val dx = toX - fromX
        val dz = toZ - fromZ
        val deg = Math.toDegrees(atan2(dx, -dz)).toFloat()
        return ((deg % 360f) + 360f) % 360f
    }

    fun headingToCardinal(deg: Float): String {
        val norm = ((deg % 360f) + 360f) % 360f
        val idx = ((norm + 22.5f) / 45f).toInt() % 8
        return when (idx) {
            0 -> "N"
            1 -> "NE"
            2 -> "E"
            3 -> "SE"
            4 -> "S"
            5 -> "SO"
            6 -> "O"
            else -> "NO"
        }
    }

    fun nearestAirfield(x: Double, z: Double): Airfield {
        var best = costaSur
        var bestD2 = Double.MAX_VALUE
        for (af in all) {
            val dx = x - af.centerX.toDouble()
            val dz = z - af.centerZ.toDouble()
            val d2 = dx * dx + dz * dz
            if (d2 < bestD2) {
                bestD2 = d2
                best = af
            }
        }
        return best
    }

    fun nearestAirfield(x: Float, z: Float): Airfield = nearestAirfield(x.toDouble(), z.toDouble())

    fun nearestLandmarkWaypoint(x: Double, z: Double): Pair<Waypoint, Float> {
        var best = waypoints[0]
        var bestD2 = Double.MAX_VALUE
        for (wp in waypoints) {
            val dx = x - wp.x.toDouble()
            val dz = z - wp.z.toDouble()
            val d2 = dx * dx + dz * dz
            if (d2 < bestD2) {
                bestD2 = d2
                best = wp
            }
        }
        return best to kotlin.math.sqrt(bestD2).toFloat()
    }

    fun nextDestinationFrom(x: Double, z: Double): Pair<Airfield, Float> {
        val current = nearestAirfield(x, z)
        val distToCurrent = distanceToDouble(current, x, z)
        val target = if (distToCurrent < 2500.0) {
            all.filter { it.code != current.code }
                .minByOrNull { distanceToDouble(it, x, z) } ?: sierraNorte
        } else {
            current
        }
        return target to distanceToDouble(target, x, z).toFloat()
    }

    fun distanceToDouble(af: Airfield, x: Double, z: Double): Double =
        hypot(x - af.centerX.toDouble(), z - af.centerZ.toDouble())

    fun distanceTo(af: Airfield, x: Float, z: Float): Float =
        distanceToDouble(af, x.toDouble(), z.toDouble()).toFloat()

    /** Comprueba si (x, z) cae dentro del asfalto de una pista. */
    fun findRunwayUnder(x: Float, z: Float): Airfield? {
        for (af in all) {
            val dx = x - af.centerX
            val dz = z - af.centerZ
            val along = dx * af.forwardX + dz * af.forwardZ
            val across = dx * af.rightX + dz * af.rightZ
            if (kotlin.math.abs(along) <= af.lengthM * 0.52f &&
                kotlin.math.abs(across) <= af.widthM * 0.55f
            ) {
                return af
            }
        }
        return null
    }
}
