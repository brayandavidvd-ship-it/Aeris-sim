package com.example.world

import com.example.physics.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Muestreador unificado del terreno costero-alpino-lacustre-árido de 30 km.
 * Compartido entre física (colisiones/AGL/tren/flotación), generación de chunks y mapa táctico.
 */
object WorldTerrainSampler {
    const val SEA_LEVEL = 0f

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Altura del terreno en metros en la coordenada de mundo (x, z). */
    fun getHeight(x: Float, z: Float): Float {
        // Perfil costero base: mar al Oeste (-X), tierra al Este (+X)
        val coastWarp = SimplexNoise.fbm(x * 0.00018f + 1.7f, z * 0.00018f - 0.9f, 3) * 1450f
        val coastDist = x + 1150f + coastWarp
        var landMask = smoothstep(-520f, 920f, coastDist)

        // Península / islas del Lago Esmeralda al Noroeste (-12400, -17200)
        val emDx = x + 12400f
        val emDz = z + 17200f
        val emDist = sqrt(emDx * emDx + emDz * emDz)
        if (emDist < 7200f) {
            val islandMask = 1f - smoothstep(1400f, 5200f, emDist)
            landMask = max(landMask, islandMask)
        }

        // Península costera de Bahía Azul al Suroeste (-4800, 2600)
        val baDx = x + 4800f
        val baDz = z - 2600f
        val baDist = sqrt(baDx * baDx + baDz * baDz)
        if (baDist < 4200f) {
            val penMask = 1f - smoothstep(1100f, 3400f, baDist)
            landMask = max(landMask, penMask)
        }

        // Relieve base de colinas y valles
        val baseHills = SimplexNoise.fbm(x * 0.00038f, z * 0.00038f, 4)
        val microDetail = SimplexNoise.fbm(x * 0.0022f + 4.3f, z * 0.0022f - 2.1f, 2) * 12f

        // Cordilleras alpinas hacia el Este y centro-norte
        val ridge = SimplexNoise.ridgedFbm(x * 0.00026f + 0.5f, z * 0.00026f + 1.2f, 4)
        val eastMountainMask = smoothstep(550f, 4100f, coastDist) * (1f - smoothstep(10500f, 16500f, x))

        // Pico Nevado emblemático cerca de (4200, -3800)
        val pdx = x - 4200f
        val pdz = z + 3800f
        val peakDist = sqrt(pdx * pdx + pdz * pdz)
        val heroPeak = (1f - smoothstep(0f, 2600f, peakDist)) * 560f

        // Meseta árida y cañón al Este (x > 11000)
        val mesaBlend = smoothstep(11500f, 17500f, x)
        val canyonNoise = SimplexNoise.fbm(x * 0.00022f + 9.2f, z * 0.00032f - 4.1f, 3)
        val canyonCarve = smoothstep(0.42f, 0.58f, abs(canyonNoise))
        val mesaHeight = 142f + canyonCarve * 185f + microDetail * 1.4f

        var h = -38f * (1f - landMask) +
            landMask * (18f + baseHills * 68f + eastMountainMask * ridge * 640f + microDetail) +
            heroPeak * landMask

        // Mezcla suave hacia la meseta rocosa árida en el Este
        if (mesaBlend > 0.001f) {
            h = h * (1f - mesaBlend) + mesaHeight * mesaBlend
        }

        // Lago alpino panorámico en (1950, -1850)
        val ldx = x - 1950f
        val ldz = z + 1850f
        val lakeDist = sqrt(ldx * ldx + ldz * ldz)
        if (lakeDist < 900f) {
            val lakeMask = 1f - smoothstep(320f, 880f, lakeDist)
            h = h * (1f - lakeMask) + (-14f) * lakeMask
        }

        // Gran Lago Esmeralda en (-13450, -16350) para el hidroavión
        val gldx = x + 13450f
        val gldz = z + 16350f
        val gLakeDist = sqrt(gldx * gldx + gldz * gldz)
        if (gLakeDist < 1900f) {
            val lakeMask = 1f - smoothstep(680f, 1850f, gLakeDist)
            h = h * (1f - lakeMask) + (-18f) * lakeMask
        }

        // Aplanado suave alrededor de los 4 aeródromos para pistas niveladas
        for (af in WorldAirfields.all) {
            val dx = x - af.centerX
            val dz = z - af.centerZ
            val along = abs(dx * af.forwardX + dz * af.forwardZ)
            val across = abs(dx * af.rightX + dz * af.rightZ)

            val halfLen = af.lengthM * 0.5f
            val halfWid = af.widthM * 0.5f

            val distAlong = max(0f, along - halfLen - 160f)
            val distAcross = max(0f, across - halfWid - 140f)
            val dist = sqrt(distAlong * distAlong + distAcross * distAcross)

            if (dist < 620f) {
                val blend = 1f - smoothstep(0f, 620f, dist)
                h = h * (1f - blend) + af.elevationM * blend
            }
        }

        return h
    }

    /** Normal suavizada usando diferencias finitas centrales. */
    fun computeNormal(x: Float, z: Float, step: Float, out: Vec3): Vec3 {
        val hL = getHeight(x - step, z)
        val hR = getHeight(x + step, z)
        val hD = getHeight(x, z - step)
        val hU = getHeight(x, z + step)
        return out.set(hL - hR, 2f * step, hD - hU).normalize()
    }

    /** Decide si un punto (x, z) es apto para instanciar árboles de bosque. */
    fun isForestCandidate(x: Float, z: Float, h: Float, normalY: Float): Boolean {
        if (h < 10f || h > 290f || normalY < 0.80f || x > 14200f) return false
        for (af in WorldAirfields.all) {
            val dx = x - af.centerX
            val dz = z - af.centerZ
            val along = abs(dx * af.forwardX + dz * af.forwardZ)
            val across = abs(dx * af.rightX + dz * af.rightZ)
            if (along < af.lengthM * 0.72f && across < af.widthM * 2.8f + 220f) return false
        }
        val density = SimplexNoise.noise2D(x * 0.0014f + 7.1f, z * 0.0014f - 3.3f)
        return density > 0.08f
    }

    fun getSafeSurfaceHeight(x: Float, z: Float): Float = max(SEA_LEVEL, getHeight(x, z))

    fun clamp01(v: Float): Float = min(1f, max(0f, v))
}
