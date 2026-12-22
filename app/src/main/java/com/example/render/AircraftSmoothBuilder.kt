package com.example.render

import com.example.physics.AircraftType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Constructor de fuselajes suaves con perfil ojival/parabólico y normales suavizadas
 * ponderadas por área (conserva aristas nítidas en superficies móviles/puertas/quillas).
 * Permite generar mallas diferenciadas para Alta (24 segmentos) y Ultra (32 segmentos).
 */
object AircraftSmoothBuilder {

    /** Perfil de revolución suave a lo largo del eje Z con normales ponderadas por área. */
    fun MeshBuilder.addSmoothRevolutionZ(
        stations: Array<FloatArray>, // cada estación: [z, rx, ry, yOff]
        radialSegments: Int,
        xOff: Float = 0f,
        capStart: Boolean = true,
        capEnd: Boolean = true
    ) {
        val nSt = stations.size
        if (nSt < 2) return
        val cols = radialSegments
        val ringX = Array(nSt) { FloatArray(cols) }
        val ringY = Array(nSt) { FloatArray(cols) }
        val ringZ = Array(nSt) { FloatArray(cols) }
        val nrmX = Array(nSt) { FloatArray(cols) }
        val nrmY = Array(nSt) { FloatArray(cols) }
        val nrmZ = Array(nSt) { FloatArray(cols) }

        val step = (2.0 * PI / cols).toFloat()
        for (s in 0 until nSt) {
            val z = stations[s][0]
            val rx = stations[s][1]
            val ry = stations[s][2]
            val yOff = stations[s][3]
            for (c in 0 until cols) {
                val a = c * step
                ringX[s][c] = xOff + cos(a) * rx
                ringY[s][c] = yOff + sin(a) * ry
                ringZ[s][c] = z
            }
        }

        // Acumular normales de cara ponderadas por área en cada vértice de la malla suave
        for (s in 0 until nSt - 1) {
            for (c in 0 until cols) {
                val cn = (c + 1) % cols
                val x0 = ringX[s][c]; val y0 = ringY[s][c]; val z0 = ringZ[s][c]
                val x1 = ringX[s][cn]; val y1 = ringY[s][cn]; val z1 = ringZ[s][cn]
                val x2 = ringX[s + 1][cn]; val y2 = ringY[s + 1][cn]; val z2 = ringZ[s + 1][cn]
                val x3 = ringX[s + 1][c]; val y3 = ringY[s + 1][c]; val z3 = ringZ[s + 1][c]

                // Triángulo 1: (0, 1, 2)
                var ux = x1 - x0; var uy = y1 - y0; var uz = z1 - z0
                var vx = x2 - x0; var vy = y2 - y0; var vz = z2 - z0
                var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
                nrmX[s][c] += nx; nrmY[s][c] += ny; nrmZ[s][c] += nz
                nrmX[s][cn] += nx; nrmY[s][cn] += ny; nrmZ[s][cn] += nz
                nrmX[s + 1][cn] += nx; nrmY[s + 1][cn] += ny; nrmZ[s + 1][cn] += nz

                // Triángulo 2: (0, 2, 3)
                ux = x2 - x0; uy = y2 - y0; uz = z2 - z0
                vx = x3 - x0; vy = y3 - y0; vz = z3 - z0
                nx = uy * vz - uz * vy; ny = uz * vx - ux * vz; nz = ux * vy - uy * vx
                nrmX[s][c] += nx; nrmY[s][c] += ny; nrmZ[s][c] += nz
                nrmX[s + 1][cn] += nx; nrmY[s + 1][cn] += ny; nrmZ[s + 1][cn] += nz
                nrmX[s + 1][c] += nx; nrmY[s + 1][c] += ny; nrmZ[s + 1][c] += nz
            }
        }

        // Normalizar normales suavizadas
        for (s in 0 until nSt) {
            for (c in 0 until cols) {
                val len = sqrt(nrmX[s][c] * nrmX[s][c] + nrmY[s][c] * nrmY[s][c] + nrmZ[s][c] * nrmZ[s][c])
                if (len > 1e-6f) {
                    nrmX[s][c] /= len; nrmY[s][c] /= len; nrmZ[s][c] /= len
                } else {
                    val a = c * step
                    nrmX[s][c] = cos(a); nrmY[s][c] = sin(a); nrmZ[s][c] = 0f
                }
            }
        }

        // Emitir superficie suavizada
        for (s in 0 until nSt - 1) {
            for (c in 0 until cols) {
                val cn = (c + 1) % cols
                addSmoothTri(
                    ringX[s][c], ringY[s][c], ringZ[s][c], nrmX[s][c], nrmY[s][c], nrmZ[s][c],
                    ringX[s][cn], ringY[s][cn], ringZ[s][cn], nrmX[s][cn], nrmY[s][cn], nrmZ[s][cn],
                    ringX[s + 1][cn], ringY[s + 1][cn], ringZ[s + 1][cn], nrmX[s + 1][cn], nrmY[s + 1][cn], nrmZ[s + 1][cn]
                )
                addSmoothTri(
                    ringX[s][c], ringY[s][c], ringZ[s][c], nrmX[s][c], nrmY[s][c], nrmZ[s][c],
                    ringX[s + 1][cn], ringY[s + 1][cn], ringZ[s + 1][cn], nrmX[s + 1][cn], nrmY[s + 1][cn], nrmZ[s + 1][cn],
                    ringX[s + 1][c], ringY[s + 1][c], ringZ[s + 1][c], nrmX[s + 1][c], nrmY[s + 1][c], nrmZ[s + 1][c]
                )
            }
        }

        // Tapas planas (normales duras en extremos)
        if (capStart && (stations[0][1] > 0.005f || stations[0][2] > 0.005f)) {
            val z = stations[0][0]; val yo = stations[0][3]
            for (c in 0 until cols) {
                val cn = (c + 1) % cols
                addTri(xOff, yo, z, ringX[0][cn], ringY[0][cn], z, ringX[0][c], ringY[0][c], z)
            }
        }
        if (capEnd && (stations[nSt - 1][1] > 0.005f || stations[nSt - 1][2] > 0.005f)) {
            val s = nSt - 1
            val z = stations[s][0]; val yo = stations[s][3]
            for (c in 0 until cols) {
                val cn = (c + 1) % cols
                addTri(xOff, yo, z, ringX[s][c], ringY[s][c], z, ringX[s][cn], ringY[s][cn], z)
            }
        }
    }

    /** Genera estaciones con transición parabólica/ojival suave entre nariz, cabina y cono de cola. */
    fun buildOgiveStations(
        zNose: Float, rNose: Float,
        zBodyStart: Float, rxBody: Float, ryBody: Float, yOffBody: Float,
        zBodyEnd: Float,
        zTail: Float, rxTail: Float, ryTail: Float, yOffTail: Float,
        noseSteps: Int = 5,
        tailSteps: Int = 4,
        yOffNose: Float = -0.04f
    ): Array<FloatArray> {
        val list = ArrayList<FloatArray>(noseSteps + tailSteps + 3)
        for (i in 0..noseSteps) {
            val t = i.toFloat() / noseSteps
            // Curva elíptica/smoothstep para nariz continua sin escalones
            val curve = sqrt(t * (2f - t))
            val z = zNose + (zBodyStart - zNose) * t
            val rx = rNose + (rxBody - rNose) * curve
            val ry = rNose + (ryBody - rNose) * curve
            val yo = yOffNose + (yOffBody - yOffNose) * t * t * (3f - 2f * t)
            list.add(floatArrayOf(z, rx, ry, yo))
        }
        list.add(floatArrayOf((zBodyStart + zBodyEnd) * 0.5f, rxBody * 1.02f, ryBody * 1.01f, yOffBody + 0.01f))
        list.add(floatArrayOf(zBodyEnd, rxBody * 0.94f, ryBody * 0.95f, yOffBody + 0.02f))
        for (i in 1..tailSteps) {
            val t = i.toFloat() / tailSteps
            val s = t * t * (3f - 2f * t)
            val z = zBodyEnd + (zTail - zBodyEnd) * t
            val rx = rxBody * 0.94f + (rxTail - rxBody * 0.94f) * s
            val ry = ryBody * 0.95f + (ryTail - ryBody * 0.95f) * s
            val yo = yOffBody + 0.02f + (yOffTail - (yOffBody + 0.02f)) * s
            list.add(floatArrayOf(z, rx, ry, yo))
        }
        return list.toTypedArray()
    }

    /** Ala perfilada con aristas marcadas en borde de fuga para silueta aeronáutica precisa. */
    private fun MeshBuilder.addProfiledWing(
        rootX: Float, tipX: Float,
        rootY: Float, dihedral: Float,
        leadZ: Float, rootChord: Float, tipChord: Float,
        thick: Float, sideSign: Float
    ) {
        val x0 = rootX * sideSign
        val x1 = tipX * sideSign
        val y1 = rootY + dihedral
        val z0F = leadZ
        val z0B = leadZ + rootChord
        val z1F = leadZ + (rootChord - tipChord) * 0.28f
        val z1B = z1F + tipChord
        val t0 = thick
        val t1 = thick * 0.58f
        if (sideSign > 0f) {
            addQuad(x0, rootY + t0, z0F, x1, y1 + t1, z1F, x1, y1 + t1 * 0.4f, z1B, x0, rootY + t0 * 0.4f, z0B)
            addQuad(x0, rootY - t0 * 0.4f, z0B, x1, y1 - t1 * 0.4f, z1B, x1, y1 - t1, z1F, x0, rootY - t0, z0F)
            addQuad(x0, rootY - t0, z0F, x1, y1 - t1, z1F, x1, y1 + t1, z1F, x0, rootY + t0, z0F)
            addQuad(x1, y1 - t1 * 0.4f, z1B, x0, rootY - t0 * 0.4f, z0B, x0, rootY + t0 * 0.4f, z0B, x1, y1 + t1 * 0.4f, z1B)
            addQuad(x1, y1 - t1, z1F, x1, y1 - t1 * 0.4f, z1B, x1, y1 + t1 * 0.4f, z1B, x1, y1 + t1, z1F)
        } else {
            addQuad(x1, y1 + t1, z1F, x0, rootY + t0, z0F, x0, rootY + t0 * 0.4f, z0B, x1, y1 + t1 * 0.4f, z1B)
            addQuad(x1, y1 - t1 * 0.4f, z1B, x0, rootY - t0 * 0.4f, z0B, x0, rootY - t0, z0F, x1, y1 - t1, z1F)
            addQuad(x1, y1 - t1, z1F, x0, rootY - t0, z0F, x0, rootY + t0, z0F, x1, y1 + t1, z1F)
            addQuad(x0, rootY - t0 * 0.4f, z0B, x1, y1 - t1 * 0.4f, z1B, x1, y1 + t1 * 0.4f, z1B, x0, rootY + t0 * 0.4f, z0B)
            addQuad(x0, rootY - t0, z0F, x0, rootY - t0 * 0.4f, z0B, x0, rootY + t0 * 0.4f, z0B, x0, rootY + t0, z0F)
        }
    }

    /** Crea cualquiera de las 6 aeronaves en versión High (24 seg) o Ultra (32 seg). */
    fun createAircraft(type: AircraftType, ultra: Boolean): ProceduralAircraftModel {
        val seg = if (ultra) 32 else 24
        val noseSteps = if (ultra) 7 else 5
        val tailSteps = if (ultra) 6 else 4
        return when (type) {
            AircraftType.CESSNA -> createSmoothCessna(seg, noseSteps, tailSteps)
            AircraftType.SEAPLANE -> createSmoothSeaplane(seg, noseSteps, tailSteps)
            AircraftType.TURBOPROP -> createSmoothTurboprop(seg, noseSteps, tailSteps)
            AircraftType.JET -> createSmoothJet(seg, noseSteps, tailSteps)
            AircraftType.FIGHTER -> createSmoothFighter(seg, noseSteps, tailSteps)
            AircraftType.STEALTH -> createSmoothStealth(seg, noseSteps, tailSteps)
        }
    }

    private fun createSmoothCessna(seg: Int, nSteps: Int, tSteps: Int): ProceduralAircraftModel {
        val base = ProceduralMeshFactory.createCessna()
        val body = MeshBuilder().apply {
            val st = buildOgiveStations(-3.04f, 0.14f, -1.90f, 0.64f, 0.70f, 0.0f, 0.95f, 4.65f, 0.15f, 0.24f, 0.18f, nSteps, tSteps, -0.06f)
            addSmoothRevolutionZ(st, seg)
            addBox(-0.24f, -0.06f, -2.96f, 0.24f, 0.14f, 0.12f)
            addBox(0.24f, -0.06f, -2.96f, 0.24f, 0.14f, 0.12f)
            addProfiledWing(0.45f, 5.55f, 0.84f, 0.24f, -0.92f, 1.52f, 1.08f, 0.11f, -1f)
            addProfiledWing(0.45f, 5.55f, 0.84f, 0.24f, -0.92f, 1.52f, 1.08f, 0.11f, 1f)
            addQuad(-0.56f, -0.22f, -0.25f, -2.95f, 0.88f, -0.25f, -2.95f, 0.88f, -0.10f, -0.56f, -0.22f, -0.10f)
            addQuad(0.56f, -0.22f, -0.10f, 2.95f, 0.88f, -0.10f, 2.95f, 0.88f, -0.25f, 0.56f, -0.22f, -0.25f)
            addBox(-2.25f, 0.76f, -0.96f, 0.04f, 0.04f, 0.36f)
            addBox(0f, 0.96f, 1.65f, 0.04f, 0.42f, 0.14f)
            // Marcos de puertas laterales definidos
            addBox(-0.62f, 0.08f, -0.35f, 0.03f, 0.62f, 0.03f)
            addBox(0.62f, 0.08f, -0.35f, 0.03f, 0.62f, 0.03f)
            addBox(0f, 0.24f, 4.25f, 3.65f, 0.10f, 0.88f)
            addQuad(0f, 0.24f, 3.35f, 0f, 1.72f, 4.15f, 0f, 1.72f, 4.55f, 0f, 0.24f, 4.65f)
            addBox(0f, 0.98f, 4.12f, 0.11f, 1.45f, 0.95f)
        }.build()
        val canopy = MeshBuilder().apply {
            val cSt = arrayOf(
                floatArrayOf(-1.92f, 0.38f, 0.16f, 0.56f),
                floatArrayOf(-1.55f, 0.54f, 0.30f, 0.55f),
                floatArrayOf(-1.18f, 0.60f, 0.36f, 0.54f),
                floatArrayOf(0.05f, 0.58f, 0.34f, 0.44f),
                floatArrayOf(0.32f, 0.48f, 0.22f, 0.42f)
            )
            addSmoothRevolutionZ(cSt, maxOf(16, seg * 3 / 4))
        }.build()
        return copyWith(base, body, canopy)
    }

    private fun createSmoothSeaplane(seg: Int, nSteps: Int, tSteps: Int): ProceduralAircraftModel {
        val base = ProceduralMeshFactory.createSeaplane()
        val body = MeshBuilder().apply {
            val st = buildOgiveStations(-3.34f, 0.16f, -1.96f, 0.72f, 0.78f, 0.05f, 1.25f, 4.95f, 0.17f, 0.27f, 0.22f, nSteps, tSteps, -0.02f)
            addSmoothRevolutionZ(st, seg)
            addProfiledWing(0.50f, 6.10f, 0.94f, 0.28f, -0.92f, 1.62f, 1.16f, 0.12f, -1f)
            addProfiledWing(0.50f, 6.10f, 0.94f, 0.28f, -0.92f, 1.62f, 1.16f, 0.12f, 1f)
            addQuad(-0.62f, -0.22f, -0.24f, -3.25f, 0.98f, -0.24f, -3.25f, 0.98f, -0.08f, -0.62f, -0.22f, -0.08f)
            addQuad(0.62f, -0.22f, -0.08f, 3.25f, 0.98f, -0.08f, 3.25f, 0.98f, -0.24f, 0.62f, -0.22f, -0.24f)
            addBox(0f, 1.04f, 1.95f, 0.04f, 0.45f, 0.16f)
            addBox(-2.55f, 0.88f, -0.96f, 0.04f, 0.04f, 0.36f)
            addBox(0f, 0.28f, 4.55f, 4.10f, 0.12f, 0.92f)
            addBox(0f, 1.06f, 4.35f, 0.14f, 1.56f, 1.16f)
            val floatSeg = maxOf(14, seg * 2 / 3)
            for (side in floatArrayOf(-1.60f, 1.60f)) {
                val fSt = arrayOf(
                    floatArrayOf(-3.36f, 0.05f, 0.08f, -1.16f),
                    floatArrayOf(-2.55f, 0.30f, 0.26f, -1.23f),
                    floatArrayOf(-1.80f, 0.38f, 0.34f, -1.27f),
                    floatArrayOf(0.35f, 0.38f, 0.34f, -1.30f),
                    floatArrayOf(0.38f, 0.35f, 0.28f, -1.22f),
                    floatArrayOf(2.05f, 0.32f, 0.26f, -1.26f),
                    floatArrayOf(3.06f, 0.07f, 0.08f, -1.18f)
                )
                addSmoothRevolutionZ(fSt, floatSeg, xOff = side)
                // Quilla central dura y chines
                addBox(side, -1.56f, -0.82f, 0.09f, 0.14f, 2.35f)
                addBox(side - 0.30f, -1.32f, -0.85f, 0.08f, 0.07f, 2.85f)
                addBox(side + 0.30f, -1.32f, -0.85f, 0.08f, 0.07f, 2.85f)
                addBox(side * 0.72f, -0.78f, -0.95f, 0.11f, 1.18f, 0.14f)
                addBox(side * 0.72f, -0.78f, 0.85f, 0.11f, 1.18f, 0.14f)
                addBox(side, -1.22f, 3.16f, 0.05f, 0.38f, 0.32f)
            }
            addBox(0f, -1.12f, -0.95f, 3.10f, 0.10f, 0.12f)
            addBox(0f, -1.12f, 0.85f, 3.10f, 0.10f, 0.12f)
        }.build()
        val canopy = MeshBuilder().apply {
            val cSt = arrayOf(
                floatArrayOf(-2.00f, 0.42f, 0.20f, 0.60f),
                floatArrayOf(-1.45f, 0.62f, 0.34f, 0.58f),
                floatArrayOf(0.25f, 0.66f, 0.36f, 0.48f),
                floatArrayOf(0.55f, 0.52f, 0.22f, 0.45f)
            )
            addSmoothRevolutionZ(cSt, maxOf(16, seg * 3 / 4))
        }.build()
        return copyWith(base, body, canopy)
    }

    private fun createSmoothTurboprop(seg: Int, nSteps: Int, tSteps: Int): ProceduralAircraftModel {
        val base = ProceduralMeshFactory.createTurboprop()
        val body = MeshBuilder().apply {
            val st = buildOgiveStations(-6.20f, 0.10f, -3.95f, 0.99f, 1.00f, 0.0f, 3.05f, 7.35f, 0.22f, 0.30f, 0.36f, nSteps, tSteps, -0.06f)
            addSmoothRevolutionZ(st, seg)
            addProfiledWing(0.65f, 9.25f, 0.94f, 0.28f, -1.10f, 2.25f, 1.48f, 0.16f, -1f)
            addProfiledWing(0.65f, 9.25f, 0.94f, 0.28f, -1.10f, 2.25f, 1.48f, 0.16f, 1f)
            val nacSeg = maxOf(16, seg * 3 / 4)
            for (side in floatArrayOf(-3.35f, 3.35f)) {
                val nSt = buildOgiveStations(-2.24f, 0.30f, -1.55f, 0.48f, 0.48f, 0.58f, 0.50f, 1.44f, 0.40f, 0.40f, 0.62f, 3, 3, 0.56f)
                addSmoothRevolutionZ(nSt, nacSeg, xOff = side)
                addBox(side, 0.18f, -2.06f, 0.36f, 0.18f, 0.22f)
            }
            addBox(-1.12f, -0.78f, 0.45f, 0.28f, 0.34f, 1.45f)
            addBox(1.12f, -0.78f, 0.45f, 0.28f, 0.34f, 1.45f)
            addBox(0f, 1.16f, -1.2f, 0.06f, 0.38f, 0.22f)
            addBox(0f, 1.18f, 1.8f, 0.05f, 0.34f, 0.18f)
            addBox(0f, 1.92f, 6.25f, 0.22f, 2.95f, 1.95f)
            addBox(0f, 3.38f, 6.55f, 6.10f, 0.16f, 1.28f)
        }.build()
        return copyWith(base, body, base.canopy)
    }

    private fun createSmoothJet(seg: Int, nSteps: Int, tSteps: Int): ProceduralAircraftModel {
        val base = ProceduralMeshFactory.createLightJet()
        val body = MeshBuilder().apply {
            val st = buildOgiveStations(-6.75f, 0.06f, -4.25f, 0.90f, 0.92f, 0.0f, 2.65f, 7.05f, 0.20f, 0.28f, 0.30f, nSteps, tSteps, -0.05f)
            addSmoothRevolutionZ(st, seg)
            addProfiledWing(0.55f, 7.90f, -0.35f, 0.34f, -0.95f, 2.15f, 1.15f, 0.14f, -1f)
            addProfiledWing(0.55f, 7.90f, -0.35f, 0.34f, -0.95f, 2.15f, 1.15f, 0.14f, 1f)
            addBox(-7.90f, 0.30f, -0.25f, 0.08f, 0.82f, 0.65f)
            addBox(7.90f, 0.30f, -0.25f, 0.08f, 0.82f, 0.65f)
            val nacSeg = maxOf(16, seg * 3 / 4)
            for (side in floatArrayOf(-1.36f, 1.36f)) {
                val nSt = buildOgiveStations(1.96f, 0.36f, 2.40f, 0.45f, 0.45f, 0.44f, 4.10f, 4.98f, 0.38f, 0.38f, 0.44f, 3, 2, 0.44f)
                addSmoothRevolutionZ(nSt, nacSeg, xOff = side)
            }
            addBox(0f, 1.55f, 5.75f, 0.22f, 2.6f, 1.85f)
            addBox(0f, 2.82f, 6.15f, 5.45f, 0.14f, 1.15f)
            addBox(0f, 1.04f, -1.6f, 0.05f, 0.36f, 0.20f)
        }.build()
        return copyWith(base, body, base.canopy)
    }

    private fun createSmoothFighter(seg: Int, nSteps: Int, tSteps: Int): ProceduralAircraftModel {
        val base = ProceduralMeshFactory.createFighter()
        val body = MeshBuilder().apply {
            val st = buildOgiveStations(-7.50f, 0.03f, -3.55f, 0.72f, 0.58f, 0.0f, 4.40f, 5.48f, 0.48f, 0.48f, 0.0f, nSteps, tSteps, -0.04f)
            addSmoothRevolutionZ(st, seg)
            addBox(-1.04f, -0.05f, -0.6f, 0.56f, 0.62f, 4.45f)
            addBox(1.04f, -0.05f, -0.6f, 0.56f, 0.62f, 4.45f)
            addQuad(-0.9f, 0.0f, -1.6f, -5.35f, -0.08f, 2.2f, -5.35f, -0.08f, 3.2f, -0.9f, 0.0f, 3.4f)
            addQuad(-0.9f, 0.08f, -1.6f, -0.9f, 0.08f, 3.4f, -5.35f, 0.0f, 3.2f, -5.35f, 0.0f, 2.2f)
            addQuad(0.9f, 0.0f, -1.6f, 0.9f, 0.0f, 3.4f, 5.35f, -0.08f, 3.2f, 5.35f, -0.08f, 2.2f)
            addQuad(0.9f, 0.08f, -1.6f, 5.35f, 0.0f, 2.2f, 5.35f, 0.0f, 3.2f, 0.9f, 0.08f, 3.4f)
            addBox(0f, 0.08f, -3.1f, 3.65f, 0.08f, 0.72f)
            addBox(-0.92f, 1.1f, 4.2f, 0.14f, 2.1f, 1.8f)
            addBox(0.92f, 1.1f, 4.2f, 0.14f, 2.1f, 1.8f)
            addBox(0f, 0.68f, 1.2f, 0.05f, 0.36f, 0.18f)
        }.build()
        val canopy = MeshBuilder().apply {
            val cSt = arrayOf(
                floatArrayOf(-4.25f, 0.08f, 0.06f, 0.44f),
                floatArrayOf(-3.45f, 0.36f, 0.34f, 0.52f),
                floatArrayOf(-2.15f, 0.54f, 0.48f, 0.56f),
                floatArrayOf(-1.05f, 0.46f, 0.38f, 0.54f),
                floatArrayOf(-0.18f, 0.24f, 0.16f, 0.48f)
            )
            addSmoothRevolutionZ(cSt, maxOf(18, seg * 3 / 4))
        }.build()
        return copyWith(base, body, canopy)
    }

    private fun createSmoothStealth(seg: Int, nSteps: Int, tSteps: Int): ProceduralAircraftModel {
        val base = ProceduralMeshFactory.createStealthFighter()
        val body = MeshBuilder().apply {
            // Furtivo mantiene chines marcados de baja observabilidad pero con mayor resolución longitudinal
            val st = buildOgiveStations(-7.82f, 0.04f, -3.35f, 1.18f, 0.48f, 0.0f, 4.15f, 5.32f, 0.78f, 0.34f, 0.0f, nSteps, tSteps, 0.0f)
            addSmoothRevolutionZ(st, seg / 2)
            addQuad(-1.1f, -0.06f, -2.1f, -6.2f, -0.08f, 2.0f, -5.8f, -0.08f, 3.6f, -1.1f, -0.06f, 4.0f)
            addQuad(-1.1f, 0.14f, -2.1f, -1.1f, 0.14f, 4.0f, -5.8f, 0.04f, 3.6f, -6.2f, 0.04f, 2.0f)
            addQuad(1.1f, -0.06f, -2.1f, 1.1f, -0.06f, 4.0f, 5.8f, -0.08f, 3.6f, 6.2f, -0.08f, 2.0f)
            addQuad(1.1f, 0.14f, -2.1f, 6.2f, 0.04f, 2.0f, 5.8f, 0.04f, 3.6f, 1.1f, 0.14f, 4.0f)
            addQuad(-1.35f, 0.25f, 2.6f, -2.45f, 1.85f, 4.9f, -2.35f, 1.85f, 5.8f, -1.25f, 0.25f, 4.8f)
            addQuad(-1.25f, 0.25f, 4.8f, -2.35f, 1.85f, 5.8f, -2.45f, 1.85f, 4.9f, -1.35f, 0.25f, 2.6f)
            addQuad(1.35f, 0.25f, 2.6f, 1.25f, 0.25f, 4.8f, 2.35f, 1.85f, 5.8f, 2.45f, 1.85f, 4.9f)
            addQuad(1.25f, 0.25f, 4.8f, 1.35f, 0.25f, 2.6f, 2.45f, 1.85f, 4.9f, 2.35f, 1.85f, 5.8f)
            addTaperedCylinderZ(4.1f, 0.44f, 0.34f, 0f, 5.3f, 0.38f, 0.28f, 0f, seg / 2, xOff = -0.68f)
            addTaperedCylinderZ(4.1f, 0.44f, 0.34f, 0f, 5.3f, 0.38f, 0.28f, 0f, seg / 2, xOff = 0.68f)
        }.build()
        val canopy = MeshBuilder().apply {
            val cSt = arrayOf(
                floatArrayOf(-4.52f, 0.12f, 0.08f, 0.40f),
                floatArrayOf(-3.45f, 0.48f, 0.36f, 0.49f),
                floatArrayOf(-2.20f, 0.62f, 0.44f, 0.52f),
                floatArrayOf(-1.05f, 0.52f, 0.34f, 0.49f),
                floatArrayOf(-0.10f, 0.26f, 0.14f, 0.44f)
            )
            addSmoothRevolutionZ(cSt, maxOf(18, seg * 3 / 4))
        }.build()
        return copyWith(base, body, canopy)
    }

    private fun copyWith(
        base: ProceduralAircraftModel,
        fuselage: SimpleMesh,
        canopy: SimpleMesh
    ): ProceduralAircraftModel = ProceduralAircraftModel(
        fuselage = fuselage,
        canopy = canopy,
        leftAileron = base.leftAileron,
        rightAileron = base.rightAileron,
        leftFlap = base.leftFlap,
        rightFlap = base.rightFlap,
        elevator = base.elevator,
        rudder = base.rudder,
        gear = base.gear,
        propOrSpinner = base.propOrSpinner,
        afterburnerCone = base.afterburnerCone,
        aileronPivotZ = base.aileronPivotZ,
        aileronPivotY = base.aileronPivotY,
        flapPivotZ = base.flapPivotZ,
        flapPivotY = base.flapPivotY,
        elevatorPivotZ = base.elevatorPivotZ,
        elevatorPivotY = base.elevatorPivotY,
        rudderPivotZ = base.rudderPivotZ,
        rudderPivotY = base.rudderPivotY,
        propOffsetZ = base.propOffsetZ,
        propOffsetX = base.propOffsetX,
        propOffsetY = base.propOffsetY,
        afterburnerOffsetZ = base.afterburnerOffsetZ,
        afterburnerOffsetX = base.afterburnerOffsetX,
        livery = base.livery,
        trafficLod = base.trafficLod,
        propRadius = base.propRadius,
        landingLightY = base.landingLightY,
        landingLightZ = base.landingLightZ,
        beaconY = base.beaconY,
        beaconZ = base.beaconZ
    )
}
