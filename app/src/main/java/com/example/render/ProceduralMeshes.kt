package com.example.render

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Malla procedural con posiciones y normales intercaladas (x, y, z, nx, ny, nz).
 */
class SimpleMesh(val vertexData: FloatArray) {
    val vertexCount: Int = vertexData.size / 6
    val buffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertexData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(vertexData)
            position(0)
        }
}

/**
 * Constructor procedural de primitivas 3D con normales planas/suavizadas.
 */
class MeshBuilder {
    private val data = ArrayList<Float>(1024)

    fun addTri(
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float
    ) {
        val ux = x2 - x1; val uy = y2 - y1; val uz = z2 - z1
        val vx = x3 - x1; val vy = y3 - y1; val vz = z3 - z1
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 1e-6f) {
            nx /= len; ny /= len; nz /= len
        } else {
            ny = 1f
        }
        push(x1, y1, z1, nx, ny, nz)
        push(x2, y2, z2, nx, ny, nz)
        push(x3, y3, z3, nx, ny, nz)
    }

    fun addSmoothTri(
        x1: Float, y1: Float, z1: Float, nx1: Float, ny1: Float, nz1: Float,
        x2: Float, y2: Float, z2: Float, nx2: Float, ny2: Float, nz2: Float,
        x3: Float, y3: Float, z3: Float, nx3: Float, ny3: Float, nz3: Float
    ) {
        push(x1, y1, z1, nx1, ny1, nz1)
        push(x2, y2, z2, nx2, ny2, nz2)
        push(x3, y3, z3, nx3, ny3, nz3)
    }

    fun addQuad(
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        x4: Float, y4: Float, z4: Float
    ) {
        addTri(x1, y1, z1, x2, y2, z2, x3, y3, z3)
        addTri(x1, y1, z1, x3, y3, z3, x4, y4, z4)
    }

    fun addBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
        val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
        val x0 = cx - hx; val x1 = cx + hx
        val y0 = cy - hy; val y1 = cy + hy
        val z0 = cz - hz; val z1 = cz + hz
        addQuad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1)
        addQuad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0)
        addQuad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1)
        addQuad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0)
        addQuad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0)
        addQuad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1)
    }

    /** Esfera unitaria suave para luces de navegación, halos y globos de patrulla. */
    fun addSphere(radius: Float, latSeg: Int = 10, lonSeg: Int = 14) {
        for (i in 0 until latSeg) {
            val t0 = (i.toFloat() / latSeg) * PI.toFloat()
            val t1 = ((i + 1).toFloat() / latSeg) * PI.toFloat()
            val sinT0 = sin(t0); val cosT0 = cos(t0)
            val sinT1 = sin(t1); val cosT1 = cos(t1)
            for (j in 0 until lonSeg) {
                val p0 = (j.toFloat() / lonSeg) * 2f * PI.toFloat()
                val p1 = ((j + 1).toFloat() / lonSeg) * 2f * PI.toFloat()
                val cosP0 = cos(p0); val sinP0 = sin(p0)
                val cosP1 = cos(p1); val sinP1 = sin(p1)

                val n1x = sinT0 * cosP0; val n1y = cosT0; val n1z = sinT0 * sinP0
                val n2x = sinT1 * cosP0; val n2y = cosT1; val n2z = sinT1 * sinP0
                val n3x = sinT1 * cosP1; val n3y = cosT1; val n3z = sinT1 * sinP1
                val n4x = sinT0 * cosP1; val n4y = cosT0; val n4z = sinT0 * sinP1

                addSmoothTri(
                    n1x * radius, n1y * radius, n1z * radius, n1x, n1y, n1z,
                    n2x * radius, n2y * radius, n2z * radius, n2x, n2y, n2z,
                    n3x * radius, n3y * radius, n3z * radius, n3x, n3y, n3z
                )
                addSmoothTri(
                    n1x * radius, n1y * radius, n1z * radius, n1x, n1y, n1z,
                    n3x * radius, n3y * radius, n3z * radius, n3x, n3y, n3z,
                    n4x * radius, n4y * radius, n4z * radius, n4x, n4y, n4z
                )
            }
        }
    }

    /** Cilindro/cono ahusado alineado al eje Z (de z0 a z1), con offset X/Y opcional. */
    fun addTaperedCylinderZ(
        z0: Float, rx0: Float, ry0: Float, yOff0: Float,
        z1: Float, rx1: Float, ry1: Float, yOff1: Float,
        segments: Int = 12,
        capStart: Boolean = true,
        capEnd: Boolean = true,
        xOff: Float = 0f
    ) {
        val step = (PI * 2.0 / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)

            val p00x = xOff + c0 * rx0; val p00y = yOff0 + s0 * ry0
            val p01x = xOff + c1 * rx0; val p01y = yOff0 + s1 * ry0
            val p10x = xOff + c0 * rx1; val p10y = yOff1 + s0 * ry1
            val p11x = xOff + c1 * rx1; val p11y = yOff1 + s1 * ry1

            addQuad(p00x, p00y, z0, p01x, p01y, z0, p11x, p11y, z1, p10x, p10y, z1)
            if (capStart && (rx0 > 0.001f || ry0 > 0.001f)) {
                addTri(xOff, yOff0, z0, p01x, p01y, z0, p00x, p00y, z0)
            }
            if (capEnd && (rx1 > 0.001f || ry1 > 0.001f)) {
                addTri(xOff, yOff1, z1, p10x, p10y, z1, p11x, p11y, z1)
            }
        }
    }

    /** Cono vertical (para árboles de pino instanciados o techos). */
    fun addConeY(baseY: Float, tipY: Float, radius: Float, segments: Int = 7) {
        val step = (PI * 2.0 / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            addTri(
                cos(a0) * radius, baseY, sin(a0) * radius,
                0f, tipY, 0f,
                cos(a1) * radius, baseY, sin(a1) * radius
            )
        }
    }

    /** Cilindro vertical alineado al eje Y (para faro y molinos). */
    fun addCylinderY(baseY: Float, topY: Float, rBase: Float, rTop: Float, segments: Int = 12) {
        val step = (PI * 2.0 / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            addQuad(
                c0 * rBase, baseY, s0 * rBase,
                c0 * rTop, topY, s0 * rTop,
                c1 * rTop, topY, s1 * rTop,
                c1 * rBase, baseY, s1 * rBase
            )
        }
    }

    /** Toroide alineado al plano XY (para los aros de la Carrera por Aros). */
    fun addTorusZ(majorR: Float, minorR: Float, majorSeg: Int = 28, minorSeg: Int = 8) {
        for (i in 0 until majorSeg) {
            val u0 = (i.toFloat() / majorSeg) * 2f * PI.toFloat()
            val u1 = ((i + 1).toFloat() / majorSeg) * 2f * PI.toFloat()
            for (j in 0 until minorSeg) {
                val v0 = (j.toFloat() / minorSeg) * 2f * PI.toFloat()
                val v1 = ((j + 1).toFloat() / minorSeg) * 2f * PI.toFloat()
                val p1 = torusPoint(majorR, minorR, u0, v0)
                val p2 = torusPoint(majorR, minorR, u1, v0)
                val p3 = torusPoint(majorR, minorR, u1, v1)
                val p4 = torusPoint(majorR, minorR, u0, v1)
                addQuad(p1[0], p1[1], p1[2], p2[0], p2[1], p2[2], p3[0], p3[1], p3[2], p4[0], p4[1], p4[2])
            }
        }
    }

    private fun torusPoint(R: Float, r: Float, u: Float, v: Float): FloatArray {
        val x = (R + r * cos(v)) * cos(u)
        val y = (R + r * cos(v)) * sin(u)
        val z = r * sin(v)
        return floatArrayOf(x, y, z)
    }

    private fun push(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
        data.add(x); data.add(y); data.add(z)
        data.add(nx * normalScale); data.add(ny * normalScale); data.add(nz * normalScale)
    }

    private var normalScale: Float = 1f

    private inline fun withMaterial(code: Float, block: () -> Unit) {
        val prev = normalScale
        normalScale = code
        try {
            block()
        } finally {
            normalScale = prev
        }
    }

    /** Cilindro alineado al eje Y desplazado en (cx, cz), ideal para montantes y pistones oleo. */
    private fun addStrutCylinderY(
        cx: Float, cz: Float,
        y0: Float, y1: Float,
        rBottom: Float, rTop: Float,
        segments: Int = 10
    ) {
        val step = (PI * 2.0 / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            addQuad(
                cx + c0 * rBottom, y0, cz + s0 * rBottom,
                cx + c1 * rBottom, y0, cz + s1 * rBottom,
                cx + c1 * rTop, y1, cz + s1 * rTop,
                cx + c0 * rTop, y1, cz + s0 * rTop
            )
        }
    }

    /** Tira/brazo diagonal fino entre dos puntos (para tirantes de tren de aterrizaje). */
    private fun addBrace(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        halfThick: Float
    ) {
        val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-4f) return
        // Eje perpendicular horizontal sencillo para dar volumen 3D al tirante
        val px = if (kotlin.math.abs(dy / len) < 0.9f) 0f else halfThick
        val pz = if (kotlin.math.abs(dy / len) < 0.9f) halfThick else 0f
        val py = halfThick * 0.65f
        addQuad(x0 - px, y0 - py, z0 - pz, x1 - px, y1 - py, z1 - pz, x1 + px, y1 - py, z1 + pz, x0 + px, y0 - py, z0 + pz)
        addQuad(x0 + px, y0 + py, z0 + pz, x1 + px, y1 + py, z1 + pz, x1 - px, y1 + py, z1 - pz, x0 - px, y0 + py, z0 - pz)
        addQuad(x0 - px, y0 + py, z0 - pz, x1 - px, y1 + py, z1 - pz, x1 - px, y1 - py, z1 - pz, x0 - px, y0 - py, z0 - pz)
        addQuad(x0 + px, y0 - py, z0 + pz, x1 + px, y1 - py, z1 + pz, x1 + px, y1 + py, z1 + pz, x0 + px, y0 + py, z0 + pz)
    }

    /** Anillo de revolución alrededor del eje X con normal estrictamente exterior. */
    private fun addWheelRingX(
        cx: Float, cy: Float, cz: Float,
        x0: Float, r0: Float,
        x1: Float, r1: Float,
        segments: Int = 16
    ) {
        val step = (PI * 2.0 / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val p00y = cy + c0 * r0; val p00z = cz + s0 * r0
            val p01y = cy + c1 * r0; val p01z = cz + s1 * r0
            val p10y = cy + c0 * r1; val p10z = cz + s0 * r1
            val p11y = cy + c1 * r1; val p11z = cz + s1 * r1
            addQuad(x0, p00y, p00z, x0, p01y, p01z, x1, p11y, p11z, x1, p10y, p10z)
        }
    }

    /** Disco plano perpendicular al eje X (side = -1f cara izquierda, +1f cara derecha). */
    private fun addWheelDiscX(
        x: Float, cy: Float, cz: Float,
        radius: Float, side: Float,
        segments: Int = 16
    ) {
        val step = (PI * 2.0 / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val y0 = cy + cos(a0) * radius; val z0 = cz + sin(a0) * radius
            val y1 = cy + cos(a1) * radius; val z1 = cz + sin(a1) * radius
            if (side < 0f) {
                addTri(x, cy, cz, x, y1, z1, x, y0, z0)
            } else {
                addTri(x, cy, cz, x, y0, z0, x, y1, z1)
            }
        }
    }

    /**
     * Rueda detallada de tren de aterrizaje (16 segmentos, chaflán, flanco, rin hundido y cubo metálico).
     * Códigos de material en longitud de normal: 1=goma mate, 2=rin aluminio, 3=montante gris, 4=pistón brillante.
     */
    fun addDetailedWheelX(
        cx: Float, cy: Float, cz: Float,
        width: Float, radius: Float,
        segments: Int = 16
    ) {
        val hw = width * 0.5f
        val chamf = kotlin.math.min(hw * 0.24f, radius * 0.16f)
        val rimR = radius * 0.56f
        val hubR = rimR * 0.36f
        val recess = hw * 0.26f
        val innerX = hw - recess

        // Neumático de goma mate (#22262B, mat = 1f)
        withMaterial(1f) {
            // Flanco izquierdo + chaflán + banda de rodadura + chaflán derecho + flanco derecho
            addWheelRingX(cx, cy, cz, cx - hw, rimR, cx - hw, radius - chamf, segments)
            addWheelRingX(cx, cy, cz, cx - hw, radius - chamf, cx - hw + chamf, radius, segments)
            addWheelRingX(cx, cy, cz, cx - hw + chamf, radius, cx + hw - chamf, radius, segments)
            addWheelRingX(cx, cy, cz, cx + hw - chamf, radius, cx + hw, radius - chamf, segments)
            addWheelRingX(cx, cy, cz, cx + hw, radius - chamf, cx + hw, rimR, segments)
        }

        // Rin y cubo metálico hundido (#B8C2CC, mat = 2f)
        withMaterial(2f) {
            // Rebaje lateral del rin en ambas caras
            addWheelRingX(cx, cy, cz, cx - hw, rimR, cx - innerX, rimR * 0.94f, segments)
            addWheelRingX(cx, cy, cz, cx + innerX, rimR * 0.94f, cx + hw, rimR, segments)
            // Disco hundido de llanta
            addWheelDiscX(cx - innerX, cy, cz, rimR * 0.94f, side = -1f, segments = segments)
            addWheelDiscX(cx + innerX, cy, cz, rimR * 0.94f, side = +1f, segments = segments)
            // Tapa de cubo central ligeramente saliente para contraste visual
            addWheelRingX(cx, cy, cz, cx - hw + recess * 0.45f, hubR, cx - innerX, hubR * 1.15f, segments)
            addWheelDiscX(cx - hw + recess * 0.45f, cy, cz, hubR, side = -1f, segments = segments)
            addWheelRingX(cx, cy, cz, cx + innerX, hubR * 1.15f, cx + hw - recess * 0.45f, hubR, segments)
            addWheelDiscX(cx + hw - recess * 0.45f, cy, cz, hubR, side = +1f, segments = segments)
        }
    }

    /** Conjunto completo de rueda + montante superior gris + pistón oleo inferior + horquilla y tirante diagonal. */
    fun addGearLeg(
        wheelX: Float, wheelY: Float, wheelZ: Float,
        wheelWidth: Float, wheelRadius: Float,
        strutX: Float, strutTopY: Float, strutZ: Float,
        strutRadius: Float,
        braceTargetX: Float = strutX,
        braceTargetY: Float = strutTopY,
        braceTargetZ: Float = strutZ + wheelRadius * 1.6f
    ) {
        addDetailedWheelX(wheelX, wheelY, wheelZ, wheelWidth, wheelRadius, segments = 16)
        val pistonTopY = wheelY + (strutTopY - wheelY) * 0.46f
        val collarY = pistonTopY + 0.04f

        // Montante superior gris claro (#7F8A96, mat = 3f) + collarín + horquilla + tirante diagonal
        withMaterial(3f) {
            addStrutCylinderY(strutX, strutZ, pistonTopY, strutTopY, strutRadius, strutRadius * 1.06f, 10)
            addStrutCylinderY(strutX, strutZ, pistonTopY - 0.03f, collarY, strutRadius * 1.24f, strutRadius * 1.24f, 10)
            // Horquilla / soporte de eje conectando el pistón a los costados de la rueda
            val axleOffset = wheelWidth * 0.5f + strutRadius * 0.45f
            val forkSideX = if (kotlin.math.abs(strutX - wheelX) < 0.04f) wheelX - axleOffset else strutX
            addBox(forkSideX, wheelY + wheelRadius * 0.14f, wheelZ, strutRadius * 0.65f, wheelRadius * 0.72f, strutRadius * 1.55f)
            addBox((forkSideX + wheelX) * 0.5f, wheelY, wheelZ, kotlin.math.abs(forkSideX - wheelX) + strutRadius * 0.4f, strutRadius * 0.75f, strutRadius * 0.75f)
            if (kotlin.math.abs(strutX - wheelX) < 0.04f) {
                val forkOtherX = wheelX + axleOffset
                addBox(forkOtherX, wheelY + wheelRadius * 0.14f, wheelZ, strutRadius * 0.65f, wheelRadius * 0.72f, strutRadius * 1.55f)
                addBox((forkOtherX + wheelX) * 0.5f, wheelY, wheelZ, kotlin.math.abs(forkOtherX - wheelX) + strutRadius * 0.4f, strutRadius * 0.75f, strutRadius * 0.75f)
            }
            // Tirante diagonal hacia panza o ala
            addBrace(strutX, pistonTopY + (strutTopY - pistonTopY) * 0.35f, strutZ, braceTargetX, braceTargetY, braceTargetZ, strutRadius * 0.42f)
        }

        // Pistón oleo inferior metálico brillante (#CBD4DC, mat = 4f)
        withMaterial(4f) {
            addStrutCylinderY(strutX, strutZ, wheelY, pistonTopY, strutRadius * 0.68f, strutRadius * 0.70f, 10)
        }
    }

    fun build(): SimpleMesh = SimpleMesh(data.toFloatArray())
}

/**
 * Modelos procedurales detallados para las 6 aeronaves con superficies móviles separadas.
 */
class ProceduralAircraftModel(
    val fuselage: SimpleMesh,
    val canopy: SimpleMesh,
    val leftAileron: SimpleMesh,
    val rightAileron: SimpleMesh,
    val leftFlap: SimpleMesh,
    val rightFlap: SimpleMesh,
    val elevator: SimpleMesh,
    val rudder: SimpleMesh,
    val gear: SimpleMesh,
    val propOrSpinner: SimpleMesh?,
    val afterburnerCone: SimpleMesh?,
    val aileronPivotZ: Float,
    val aileronPivotY: Float,
    val flapPivotZ: Float,
    val flapPivotY: Float,
    val elevatorPivotZ: Float,
    val elevatorPivotY: Float,
    val rudderPivotZ: Float,
    val rudderPivotY: Float,
    val propOffsetZ: Float,
    val propOffsetX: Float = 0f, // > 0 => doble hélice simétrica en +/- X
    val propOffsetY: Float = -0.05f,
    val afterburnerOffsetZ: Float,
    val afterburnerOffsetX: Float = 0f, // > 0 => doble tobera simétrica en +/- X
    val livery: SimpleMesh? = null,
    val trafficLod: SimpleMesh = fuselage,
    val propRadius: Float = 1.08f,
    val landingLightY: Float = -0.25f,
    val landingLightZ: Float = -2.4f,
    val beaconY: Float = 1.45f,
    val beaconZ: Float = 3.8f
) {
    val lodTriangleCount: Int get() = trafficLod.vertexCount / 3
    val detailTriangleCount: Int get() =
        (fuselage.vertexCount + canopy.vertexCount + (livery?.vertexCount ?: 0) +
            leftAileron.vertexCount + rightAileron.vertexCount +
            leftFlap.vertexCount + rightFlap.vertexCount +
            elevator.vertexCount + rudder.vertexCount + gear.vertexCount +
            (propOrSpinner?.vertexCount ?: 0)) / 3
}

object ProceduralMeshFactory {

    fun createUnitCube(): SimpleMesh = MeshBuilder().apply { addBox(0f, 0f, 0f, 1f, 1f, 1f) }.build()

    fun createSphereMesh(latSeg: Int = 10, lonSeg: Int = 14): SimpleMesh =
        MeshBuilder().apply { addSphere(1f, latSeg, lonSeg) }.build()

    fun createSkyDomeCube(): SimpleMesh = MeshBuilder().apply { addBox(0f, 0f, 0f, 2f, 2f, 2f) }.build()

    fun createTreeMesh(tiers: Int = 3): SimpleMesh = MeshBuilder().apply {
        when (tiers) {
            1 -> {
                addBox(0f, 2.0f, 0f, 0.9f, 4.0f, 0.9f)
                addConeY(3.4f, 14.0f, 4.1f, 6)
            }
            2 -> {
                addBox(0f, 2.1f, 0f, 0.85f, 4.2f, 0.85f)
                addConeY(3.5f, 11.2f, 4.2f, 7)
                addConeY(7.4f, 15.2f, 3.0f, 6)
            }
            else -> {
                addBox(0f, 2.2f, 0f, 0.85f, 4.4f, 0.85f)
                addConeY(3.6f, 10.5f, 4.2f, 7)
                addConeY(7.0f, 13.8f, 3.3f, 7)
                addConeY(10.0f, 16.4f, 2.1f, 6)
            }
        }
    }.build()

    fun createRaceRingMesh(): SimpleMesh = MeshBuilder().apply {
        addTorusZ(1.0f, 0.065f, 32, 8)
    }.build()

    fun createControlTowerMesh(): SimpleMesh = MeshBuilder().apply {
        addBox(0f, 11f, 0f, 6.2f, 22f, 6.2f)
        addBox(0f, 23.5f, 0f, 11.2f, 2.2f, 11.2f)
        addBox(0f, 29.2f, 0f, 12.2f, 1.4f, 12.2f)
        addBox(0f, 33.0f, 0f, 0.5f, 7.0f, 0.5f)
    }.build()

    fun createTowerGlassMesh(): SimpleMesh = MeshBuilder().apply {
        addBox(0f, 26.6f, 0f, 9.6f, 4.2f, 9.6f)
    }.build()

    // ---------- LANDMARKS DEL MUNDO VIVO ----------

    fun createHangarMesh(): SimpleMesh = MeshBuilder().apply {
        // Nave principal + cubierta curvada/a dos aguas
        addBox(0f, 5.5f, 0f, 30f, 11f, 22f)
        addQuad(-16f, 11f, 12f, 16f, 11f, 12f, 16f, 14.2f, 0f, -16f, 14.2f, 0f)
        addQuad(16f, 11f, -12f, -16f, 11f, -12f, -16f, 14.2f, 0f, 16f, 14.2f, 0f)
        addTri(-16f, 11f, -12f, -16f, 11f, 12f, -16f, 14.2f, 0f)
        addTri(16f, 11f, 12f, 16f, 11f, -12f, 16f, 14.2f, 0f)
    }.build()

    fun createTerminalMesh(): SimpleMesh = MeshBuilder().apply {
        addBox(0f, 4.8f, 0f, 42f, 9.6f, 18f)
        addBox(0f, 10.2f, 2f, 46f, 1.3f, 21f)
        addBox(-12f, 11.4f, 0f, 8f, 2.2f, 8f)
    }.build()

    fun createHouseMesh(): SimpleMesh = MeshBuilder().apply {
        addBox(0f, 3.4f, 0f, 10.5f, 6.8f, 8.5f)
        addConeY(6.8f, 10.8f, 7.2f, 4)
    }.build()

    fun createLighthouseMesh(): SimpleMesh = MeshBuilder().apply {
        addCylinderY(0f, 28f, 4.4f, 2.6f, 14)
        addCylinderY(28f, 31.5f, 3.1f, 3.1f, 12)
        addConeY(31.5f, 36f, 3.3f, 12)
    }.build()

    fun createWindmillTowerMesh(): SimpleMesh = MeshBuilder().apply {
        addCylinderY(0f, 46f, 1.8f, 0.85f, 10)
        addBox(0f, 46.5f, 1.1f, 2.1f, 2.2f, 4.6f)
    }.build()

    fun createWindmillBladesMesh(): SimpleMesh = MeshBuilder().apply {
        for (i in 0 until 3) {
            val a = i * (2.0 * PI / 3.0)
            val dx = sin(a).toFloat()
            val dy = cos(a).toFloat()
            val px = cos(a).toFloat() * 0.55f
            val py = -sin(a).toFloat() * 0.55f
            addQuad(
                -px, -py, 0f,
                px, py, 0f,
                dx * 21f + px * 0.35f, dy * 21f + py * 0.35f, 0f,
                dx * 21f - px * 0.35f, dy * 21f - py * 0.35f, 0f
            )
            addQuad(
                px, py, 0f,
                -px, -py, 0f,
                dx * 21f - px * 0.35f, dy * 21f - py * 0.35f, 0f,
                dx * 21f + px * 0.35f, dy * 21f + py * 0.35f, 0f
            )
        }
    }.build()

    fun createWindsockMesh(): SimpleMesh = MeshBuilder().apply {
        addTaperedCylinderZ(0f, 0.55f, 0.55f, 0f, 4.2f, 0.24f, 0.24f, -0.35f, 8)
    }.build()

    fun createBridgeMesh(): SimpleMesh = MeshBuilder().apply {
        // Tablero largo + pilas en Lago Esmeralda
        addBox(0f, 16f, 0f, 420f, 2.6f, 16f)
        for (x in intArrayOf(-150, -50, 50, 150)) {
            addBox(x.toFloat(), 6f, 0f, 8f, 20f, 14f)
            addBox(x.toFloat(), 28f, -7.2f, 2.8f, 24f, 2.8f)
            addBox(x.toFloat(), 28f, 7.2f, 2.8f, 24f, 2.8f)
        }
    }.build()

    // ---------- BLANCOS Y MISILES DE MODO COMBATE ----------

    fun createDroneMesh(): SimpleMesh = MeshBuilder().apply {
        addTaperedCylinderZ(-6.5f, 0.4f, 0.4f, 0f, 6.5f, 1.2f, 0.7f, 0f, 10)
        addBox(0f, 0f, 0.4f, 19f, 0.35f, 2.8f)
        addBox(-2.2f, 1.4f, 5.2f, 0.35f, 2.8f, 2.2f)
        addBox(2.2f, 1.4f, 5.2f, 0.35f, 2.8f, 2.2f)
    }.build()

    fun createBalloonMesh(): SimpleMesh = MeshBuilder().apply {
        addSphere(11f, 10, 14)
        addBox(0f, -15f, 0f, 3.5f, 3.5f, 3.5f)
    }.build()

    fun createGroundTargetMesh(): SimpleMesh = MeshBuilder().apply {
        addBox(0f, 4f, 0f, 12f, 8f, 12f)
        addCylinderY(8f, 15f, 2.2f, 1.0f, 10)
    }.build()

    fun createMissileMesh(): SimpleMesh = MeshBuilder().apply {
        addTaperedCylinderZ(-2.6f, 0.04f, 0.04f, 0f, -1.5f, 0.24f, 0.24f, 0f, 8)
        addTaperedCylinderZ(-1.5f, 0.24f, 0.24f, 0f, 2.2f, 0.24f, 0.24f, 0f, 8)
        addBox(0f, 0f, 1.7f, 1.15f, 0.06f, 0.75f)
        addBox(0f, 0f, 1.7f, 0.06f, 1.15f, 0.75f)
    }.build()

    /** Disco translúcido para efecto de hélice girando a altas RPM. */
    fun createPropBlurDisc(segments: Int = 20): SimpleMesh = MeshBuilder().apply {
        val step = (2.0 * PI / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            addSmoothTri(
                0f, 0f, 0f, 0f, 0f, -1f,
                cos(a0), sin(a0), 0f, 0f, 0f, -1f,
                cos(a1), sin(a1), 0f, 0f, 0f, -1f
            )
            addSmoothTri(
                0f, 0f, 0f, 0f, 0f, 1f,
                cos(a1), sin(a1), 0f, 0f, 0f, 1f,
                cos(a0), sin(a0), 0f, 0f, 0f, 1f
            )
        }
    }.build()

    /** Cono suave de luz de aterrizaje hacia -Z. */
    fun createLandingLightCone(segments: Int = 12): SimpleMesh = MeshBuilder().apply {
        addTaperedCylinderZ(0f, 0.14f, 0.14f, 0f, -18f, 2.8f, 1.8f, -1.6f, segments, capStart = false, capEnd = false)
    }.build()

    /** Plataforma circular giratoria mate para el Hangar showroom (cara superior exacta y = 0.025f). */
    fun createHangarPlatformMesh(radius: Float = 13.5f, segments: Int = 72): SimpleMesh = MeshBuilder().apply {
        val topY = HangarShowroomFactory.PLATFORM_TOP_Y
        val step = (2.0 * PI / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            // Cara superior plana
            addSmoothTri(
                0f, topY, 0f, 0f, 1f, 0f,
                c1 * radius, topY, s1 * radius, 0f, 1f, 0f,
                c0 * radius, topY, s0 * radius, 0f, 1f, 0f
            )
            // Faldón cilíndrico biselado bajando exactamente a y = 0.00f
            addQuad(
                c0 * radius, topY, s0 * radius,
                c1 * radius, topY, s1 * radius,
                c1 * (radius + 0.16f), 0.0f, s1 * (radius + 0.16f),
                c0 * (radius + 0.16f), 0.0f, s0 * (radius + 0.16f)
            )
        }
    }.build()

    /** Anillo sutil circular para borde de plataforma showroom (y = 0.038f, >= 64 segmentos). */
    fun createHangarGlowRingMesh(innerR: Float = 12.6f, outerR: Float = 12.95f, segments: Int = 72): SimpleMesh = MeshBuilder().apply {
        val ringY = HangarShowroomFactory.MARKINGS_Y
        val step = (2.0 * PI / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            addQuad(
                c0 * innerR, ringY, s0 * innerR,
                c1 * innerR, ringY, s1 * innerR,
                c1 * outerR, ringY, s1 * outerR,
                c0 * outerR, ringY, s0 * outerR
            )
        }
    }.build()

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

    private fun createCompactTrafficLod(span: Float, len: Float, highWing: Boolean, twinTail: Boolean): SimpleMesh =
        MeshBuilder().apply {
            val h = len * 0.5f
            addTaperedCylinderZ(-h, 0.14f, 0.14f, 0f, -h * 0.52f, 0.56f, 0.56f, 0f, 8)
            addTaperedCylinderZ(-h * 0.52f, 0.56f, 0.56f, 0f, h * 0.40f, 0.54f, 0.54f, 0.04f, 8)
            addTaperedCylinderZ(h * 0.40f, 0.54f, 0.54f, 0.04f, h, 0.14f, 0.20f, 0.18f, 6)
            val wingY = if (highWing) 0.58f else -0.08f
            addBox(0f, wingY, -0.1f, span * 2f, 0.14f, len * 0.16f)
            addBox(0f, 0.24f, h * 0.86f, span * 0.65f, 0.10f, len * 0.09f)
            if (twinTail) {
                addBox(-0.85f, 0.85f, h * 0.80f, 0.12f, 1.35f, len * 0.14f)
                addBox(0.85f, 0.85f, h * 0.80f, 0.12f, 1.35f, len * 0.14f)
            } else {
                addBox(0f, 0.90f, h * 0.82f, 0.12f, 1.50f, len * 0.13f)
            }
        }.build()

    // ---------- 6 AERONAVES DETALLADAS + LOD TRÁFICO IA ----------

    fun createCessna(): ProceduralAircraftModel {
        val body = MeshBuilder().apply {
            // Morro / capó redondeado + tomas de aire
            addTaperedCylinderZ(-3.02f, 0.26f, 0.24f, -0.08f, -2.55f, 0.56f, 0.58f, -0.02f, 16)
            addTaperedCylinderZ(-2.55f, 0.56f, 0.58f, -0.02f, -1.95f, 0.64f, 0.70f, 0.0f, 16)
            addBox(-0.24f, -0.06f, -2.96f, 0.24f, 0.14f, 0.12f)
            addBox(0.24f, -0.06f, -2.96f, 0.24f, 0.14f, 0.12f)
            // Cabina redondeada y cola ahusada
            addTaperedCylinderZ(-1.95f, 0.64f, 0.70f, 0.0f, 0.95f, 0.58f, 0.62f, 0.02f, 16)
            addTaperedCylinderZ(0.95f, 0.58f, 0.62f, 0.02f, 4.65f, 0.16f, 0.25f, 0.18f, 12)
            // Alas altas perfiladas con diedro ligero
            addProfiledWing(0.45f, 5.55f, 0.84f, 0.24f, -0.92f, 1.52f, 1.08f, 0.11f, -1f)
            addProfiledWing(0.45f, 5.55f, 0.84f, 0.24f, -0.92f, 1.52f, 1.08f, 0.11f, 1f)
            // Montantes aerodinámicos bajo las alas
            addQuad(-0.56f, -0.22f, -0.25f, -2.95f, 0.88f, -0.25f, -2.95f, 0.88f, -0.10f, -0.56f, -0.22f, -0.10f)
            addQuad(0.56f, -0.22f, -0.10f, 2.95f, 0.88f, -0.10f, 2.95f, 0.88f, -0.25f, 0.56f, -0.22f, -0.25f)
            // Tubo pitot y antena dorsal VHF
            addBox(-2.25f, 0.76f, -0.96f, 0.04f, 0.04f, 0.36f)
            addBox(0f, 0.96f, 1.65f, 0.04f, 0.42f, 0.14f)
            // Costuras de puertas laterales (borde sutil)
            addBox(-0.62f, 0.08f, -0.35f, 0.03f, 0.62f, 0.03f)
            addBox(0.62f, 0.08f, -0.35f, 0.03f, 0.62f, 0.03f)
            // Estabilizadores de cola perfilados
            addBox(0f, 0.24f, 4.25f, 3.65f, 0.10f, 0.88f)
            addQuad(0f, 0.24f, 3.35f, 0f, 1.72f, 4.15f, 0f, 1.72f, 4.55f, 0f, 0.24f, 4.65f)
            addBox(0f, 0.98f, 4.12f, 0.11f, 1.45f, 0.95f)
        }.build()

        val livery = MeshBuilder().apply {
            // Franja azul aviación en ambos costados del fuselaje y cola
            addBox(-0.63f, 0.02f, 0.65f, 0.04f, 0.16f, 4.8f)
            addBox(0.63f, 0.02f, 0.65f, 0.04f, 0.16f, 4.8f)
            addBox(0f, 1.24f, 4.22f, 0.13f, 0.24f, 0.85f)
        }.build()

        val canopy = MeshBuilder().apply {
            // Parabrisas inclinado y ventanas laterales con marcos
            addTaperedCylinderZ(-1.92f, 0.46f, 0.22f, 0.56f, -1.25f, 0.58f, 0.34f, 0.54f, 12)
            addBox(0f, 0.36f, -0.58f, 1.18f, 0.44f, 1.38f)
        }.build()

        val leftAil = MeshBuilder().apply { addBox(-4.2f, 0f, 0.14f, 2.2f, 0.07f, 0.32f) }.build()
        val rightAil = MeshBuilder().apply { addBox(4.2f, 0f, 0.14f, 2.2f, 0.07f, 0.32f) }.build()
        val leftFlap = MeshBuilder().apply { addBox(-1.9f, 0f, 0.16f, 2.0f, 0.07f, 0.36f) }.build()
        val rightFlap = MeshBuilder().apply { addBox(1.9f, 0f, 0.16f, 2.0f, 0.07f, 0.36f) }.build()
        val elev = MeshBuilder().apply { addBox(0f, 0f, 0.18f, 3.3f, 0.07f, 0.35f) }.build()
        val rud = MeshBuilder().apply { addBox(0f, 0.72f, 0.22f, 0.09f, 1.35f, 0.42f) }.build()

        val gear = MeshBuilder().apply {
            // Morro (bottom = -1.53f, gearHeightM = 1.55f)
            addGearLeg(0f, -1.32f, -1.95f, 0.22f, 0.21f, 0f, -0.43f, -1.95f, 0.055f, braceTargetX = 0f, braceTargetY = -0.43f, braceTargetZ = -1.45f)
            // Tren principal (bottom = -1.55f)
            addGearLeg(-1.28f, -1.32f, 0.15f, 0.26f, 0.23f, -1.16f, -0.39f, 0.15f, 0.062f, braceTargetX = -0.58f, braceTargetY = -0.34f, braceTargetZ = 0.15f)
            addGearLeg(1.28f, -1.32f, 0.15f, 0.26f, 0.23f, 1.16f, -0.39f, 0.15f, 0.062f, braceTargetX = 0.58f, braceTargetY = -0.34f, braceTargetZ = 0.15f)
        }.build()

        val prop = MeshBuilder().apply {
            addTaperedCylinderZ(-0.38f, 0.05f, 0.05f, 0f, 0.14f, 0.25f, 0.25f, 0f, 14)
            addBox(0f, 0f, 0f, 2.18f, 0.17f, 0.04f)
            addBox(0f, 0f, 0f, 0.17f, 2.18f, 0.04f)
        }.build()

        return ProceduralAircraftModel(
            fuselage = body, canopy = canopy,
            leftAileron = leftAil, rightAileron = rightAil,
            leftFlap = leftFlap, rightFlap = rightFlap,
            elevator = elev, rudder = rud, gear = gear,
            propOrSpinner = prop, afterburnerCone = null,
            aileronPivotZ = 0.48f, aileronPivotY = 0.94f,
            flapPivotZ = 0.48f, flapPivotY = 0.90f,
            elevatorPivotZ = 4.68f, elevatorPivotY = 0.24f,
            rudderPivotZ = 4.60f, rudderPivotY = 0.25f,
            propOffsetZ = -3.08f, afterburnerOffsetZ = 0f,
            livery = livery,
            trafficLod = createCompactTrafficLod(5.5f, 7.6f, highWing = true, twinTail = false),
            propRadius = 1.12f,
            landingLightY = -0.18f, landingLightZ = -2.95f,
            beaconY = 1.72f, beaconZ = 4.25f
        )
    }

    fun createSeaplane(): ProceduralAircraftModel {
        val body = MeshBuilder().apply {
            // Capó + tomas + cabina ancha C-206
            addTaperedCylinderZ(-3.32f, 0.28f, 0.26f, -0.02f, -2.65f, 0.62f, 0.66f, 0.04f, 16)
            addTaperedCylinderZ(-2.65f, 0.62f, 0.66f, 0.04f, -2.0f, 0.72f, 0.78f, 0.05f, 16)
            addTaperedCylinderZ(-2.0f, 0.72f, 0.78f, 0.05f, 1.25f, 0.66f, 0.72f, 0.06f, 16)
            addTaperedCylinderZ(1.25f, 0.66f, 0.72f, 0.06f, 4.95f, 0.18f, 0.28f, 0.22f, 12)
            // Ala alta con diedro suave + montantes
            addProfiledWing(0.50f, 6.10f, 0.94f, 0.28f, -0.92f, 1.62f, 1.16f, 0.12f, -1f)
            addProfiledWing(0.50f, 6.10f, 0.94f, 0.28f, -0.92f, 1.62f, 1.16f, 0.12f, 1f)
            addQuad(-0.62f, -0.22f, -0.24f, -3.25f, 0.98f, -0.24f, -3.25f, 0.98f, -0.08f, -0.62f, -0.22f, -0.08f)
            addQuad(0.62f, -0.22f, -0.08f, 3.25f, 0.98f, -0.08f, 3.25f, 0.98f, -0.24f, 0.62f, -0.22f, -0.24f)
            // Antena y pitot
            addBox(0f, 1.04f, 1.95f, 0.04f, 0.45f, 0.16f)
            addBox(-2.55f, 0.88f, -0.96f, 0.04f, 0.04f, 0.36f)
            // Cola
            addBox(0f, 0.28f, 4.55f, 4.10f, 0.12f, 0.92f)
            addBox(0f, 1.06f, 4.35f, 0.14f, 1.56f, 1.16f)
            // Flotadores anfibios gemelos detallados: quilla, escalón (step), chines, puntales y timones de agua
            for (side in floatArrayOf(-1.60f, 1.60f)) {
                // Proa afilada
                addTaperedCylinderZ(-3.35f, 0.06f, 0.09f, -1.16f, -2.0f, 0.38f, 0.34f, -1.26f, 12, xOff = side)
                // Cuerpo delantero hasta el escalón hidrodinámico
                addTaperedCylinderZ(-2.0f, 0.38f, 0.34f, -1.26f, 0.35f, 0.38f, 0.34f, -1.30f, 12, xOff = side)
                // Escalón (step) más alto atrás + popa afilada
                addTaperedCylinderZ(0.35f, 0.35f, 0.28f, -1.22f, 2.05f, 0.32f, 0.26f, -1.26f, 10, xOff = side)
                addTaperedCylinderZ(2.05f, 0.32f, 0.26f, -1.26f, 3.05f, 0.08f, 0.08f, -1.18f, 8, xOff = side)
                // Quilla central y chines laterales
                addBox(side, -1.56f, -0.82f, 0.09f, 0.14f, 2.35f)
                addBox(side - 0.30f, -1.32f, -0.85f, 0.08f, 0.07f, 2.85f)
                addBox(side + 0.30f, -1.32f, -0.85f, 0.08f, 0.07f, 2.85f)
                // Puntales + barra transversal
                addBox(side * 0.72f, -0.78f, -0.95f, 0.11f, 1.18f, 0.14f)
                addBox(side * 0.72f, -0.78f, 0.85f, 0.11f, 1.18f, 0.14f)
                // Timón de agua en popa del flotador
                addBox(side, -1.22f, 3.16f, 0.05f, 0.38f, 0.32f)
            }
            addBox(0f, -1.12f, -0.95f, 3.10f, 0.10f, 0.12f)
            addBox(0f, -1.12f, 0.85f, 3.10f, 0.10f, 0.12f)
        }.build()

        val livery = MeshBuilder().apply {
            addBox(-0.68f, 0.04f, 0.55f, 0.04f, 0.18f, 5.2f)
            addBox(0.68f, 0.04f, 0.55f, 0.04f, 0.18f, 5.2f)
            addBox(-1.60f, -1.04f, -0.3f, 0.74f, 0.08f, 4.1f)
            addBox(1.60f, -1.04f, -0.3f, 0.74f, 0.08f, 4.1f)
        }.build()

        val canopy = MeshBuilder().apply {
            addTaperedCylinderZ(-2.0f, 0.52f, 0.24f, 0.60f, -1.28f, 0.64f, 0.36f, 0.58f, 12)
            addBox(0f, 0.42f, -0.52f, 1.32f, 0.48f, 1.54f)
        }.build()

        val leftAil = MeshBuilder().apply { addBox(-4.6f, 0f, 0.14f, 2.4f, 0.08f, 0.34f) }.build()
        val rightAil = MeshBuilder().apply { addBox(4.6f, 0f, 0.14f, 2.4f, 0.08f, 0.34f) }.build()
        val leftFlap = MeshBuilder().apply { addBox(-2.0f, 0f, 0.16f, 2.2f, 0.08f, 0.38f) }.build()
        val rightFlap = MeshBuilder().apply { addBox(2.0f, 0f, 0.16f, 2.2f, 0.08f, 0.38f) }.build()
        val elev = MeshBuilder().apply { addBox(0f, 0f, 0.18f, 3.6f, 0.08f, 0.38f) }.build()
        val rud = MeshBuilder().apply { addBox(0f, 0.78f, 0.22f, 0.10f, 1.45f, 0.45f) }.build()
        val gear = MeshBuilder().apply {
            // Ruedas retráctiles detalladas en los flotadores (conservando altura exacta)
            addGearLeg(-1.60f, -1.66f, 0.25f, 0.26f, 0.19f, -1.60f, -1.36f, 0.25f, 0.045f, braceTargetX = -1.60f, braceTargetY = -1.36f, braceTargetZ = 0.55f)
            addGearLeg(1.60f, -1.66f, 0.25f, 0.26f, 0.19f, 1.60f, -1.36f, 0.25f, 0.045f, braceTargetX = 1.60f, braceTargetY = -1.36f, braceTargetZ = 0.55f)
            addGearLeg(-1.60f, -1.56f, -2.15f, 0.20f, 0.14f, -1.60f, -1.34f, -2.15f, 0.036f, braceTargetX = -1.60f, braceTargetY = -1.34f, braceTargetZ = -1.90f)
            addGearLeg(1.60f, -1.56f, -2.15f, 0.20f, 0.14f, 1.60f, -1.34f, -2.15f, 0.036f, braceTargetX = 1.60f, braceTargetY = -1.34f, braceTargetZ = -1.90f)
        }.build()
        val prop = MeshBuilder().apply {
            addTaperedCylinderZ(-0.40f, 0.06f, 0.06f, 0f, 0.15f, 0.27f, 0.27f, 0f, 14)
            addBox(0f, 0f, 0f, 2.38f, 0.18f, 0.05f)
            addBox(0f, 0f, 0f, 0.18f, 2.38f, 0.05f)
        }.build()

        return ProceduralAircraftModel(
            fuselage = body, canopy = canopy,
            leftAileron = leftAil, rightAileron = rightAil,
            leftFlap = leftFlap, rightFlap = rightFlap,
            elevator = elev, rudder = rud, gear = gear,
            propOrSpinner = prop, afterburnerCone = null,
            aileronPivotZ = 0.56f, aileronPivotY = 1.05f,
            flapPivotZ = 0.56f, flapPivotY = 0.98f,
            elevatorPivotZ = 4.92f, elevatorPivotY = 0.28f,
            rudderPivotZ = 4.88f, rudderPivotY = 0.30f,
            propOffsetZ = -3.38f, propOffsetY = 0.02f, afterburnerOffsetZ = 0f,
            livery = livery,
            trafficLod = createCompactTrafficLod(6.1f, 8.2f, highWing = true, twinTail = false),
            propRadius = 1.22f,
            landingLightY = -0.22f, landingLightZ = -3.20f,
            beaconY = 1.84f, beaconZ = 4.35f
        )
    }

    fun createTurboprop(): ProceduralAircraftModel {
        val body = MeshBuilder().apply {
            addTaperedCylinderZ(-6.15f, 0.14f, 0.14f, -0.06f, -4.05f, 0.98f, 0.98f, 0f, 16)
            addTaperedCylinderZ(-4.05f, 0.98f, 0.98f, 0f, 3.05f, 1.00f, 1.00f, 0.05f, 16)
            addTaperedCylinderZ(3.05f, 1.00f, 1.00f, 0.05f, 7.35f, 0.22f, 0.30f, 0.36f, 14)
            // Ala alta perfilada con diedro suave
            addProfiledWing(0.65f, 9.25f, 0.94f, 0.28f, -1.10f, 2.25f, 1.48f, 0.16f, -1f)
            addProfiledWing(0.65f, 9.25f, 0.94f, 0.28f, -1.10f, 2.25f, 1.48f, 0.16f, 1f)
            // Góndolas bimotor detalladas con tomas de aire y escapes
            for (side in floatArrayOf(-3.35f, 3.35f)) {
                addTaperedCylinderZ(-2.22f, 0.38f, 0.38f, 0.56f, -1.65f, 0.48f, 0.48f, 0.58f, 14, xOff = side)
                addTaperedCylinderZ(-1.65f, 0.48f, 0.48f, 0.58f, 1.42f, 0.46f, 0.46f, 0.62f, 14, xOff = side)
                addBox(side, 0.18f, -2.06f, 0.36f, 0.18f, 0.22f)
            }
            // Compuertas del tren principal en panza
            addBox(-1.12f, -0.78f, 0.45f, 0.28f, 0.34f, 1.45f)
            addBox(1.12f, -0.78f, 0.45f, 0.28f, 0.34f, 1.45f)
            // Antenas dorsales
            addBox(0f, 1.16f, -1.2f, 0.06f, 0.38f, 0.22f)
            addBox(0f, 1.18f, 1.8f, 0.05f, 0.34f, 0.18f)
            // Cola en T amplia
            addBox(0f, 1.92f, 6.25f, 0.22f, 2.95f, 1.95f)
            addBox(0f, 3.38f, 6.55f, 6.10f, 0.16f, 1.28f)
        }.build()

        val livery = MeshBuilder().apply {
            addBox(-1.01f, 0.08f, -0.4f, 0.04f, 0.22f, 6.8f)
            addBox(1.01f, 0.08f, -0.4f, 0.04f, 0.22f, 6.8f)
            addBox(0f, 2.95f, 6.45f, 0.25f, 0.38f, 1.35f)
        }.build()

        val canopy = MeshBuilder().apply {
            addBox(0f, 0.54f, -3.55f, 1.42f, 0.62f, 1.62f)
            // Fila de ventanillas de pasajeros
            for (z in floatArrayOf(-2.0f, -1.0f, 0.0f, 1.0f, 2.0f)) {
                addBox(-1.01f, 0.30f, z, 0.05f, 0.28f, 0.42f)
                addBox(1.01f, 0.30f, z, 0.05f, 0.28f, 0.42f)
            }
        }.build()

        val leftAil = MeshBuilder().apply { addBox(-6.6f, 0f, 0.18f, 3.8f, 0.09f, 0.40f) }.build()
        val rightAil = MeshBuilder().apply { addBox(6.6f, 0f, 0.18f, 3.8f, 0.09f, 0.40f) }.build()
        val leftFlap = MeshBuilder().apply { addBox(-2.9f, 0f, 0.20f, 3.2f, 0.09f, 0.46f) }.build()
        val rightFlap = MeshBuilder().apply { addBox(2.9f, 0f, 0.20f, 3.2f, 0.09f, 0.46f) }.build()
        val elev = MeshBuilder().apply { addBox(0f, 0f, 0.20f, 5.4f, 0.09f, 0.42f) }.build()
        val rud = MeshBuilder().apply { addBox(0f, 1.35f, 0.26f, 0.14f, 2.45f, 0.55f) }.build()

        val gear = MeshBuilder().apply {
            addGearLeg(0f, -1.86f, -3.95f, 0.34f, 0.26f, 0f, -0.625f, -3.95f, 0.09f, braceTargetX = 0f, braceTargetY = -0.625f, braceTargetZ = -3.35f)
            addGearLeg(-2.25f, -1.86f, 0.45f, 0.42f, 0.31f, -2.02f, -0.595f, 0.45f, 0.11f, braceTargetX = -1.20f, braceTargetY = -0.68f, braceTargetZ = 0.45f)
            addGearLeg(2.25f, -1.86f, 0.45f, 0.42f, 0.31f, 2.02f, -0.595f, 0.45f, 0.11f, braceTargetX = 1.20f, braceTargetY = -0.68f, braceTargetZ = 0.45f)
        }.build()

        // Hélices de 4 palas para el AT-42
        val prop = MeshBuilder().apply {
            addTaperedCylinderZ(-0.38f, 0.08f, 0.08f, 0f, 0.15f, 0.29f, 0.29f, 0f, 12)
            addBox(0f, 0f, 0f, 2.75f, 0.20f, 0.05f)
            addBox(0f, 0f, 0f, 0.20f, 2.75f, 0.05f)
        }.build()

        return ProceduralAircraftModel(
            fuselage = body, canopy = canopy,
            leftAileron = leftAil, rightAileron = rightAil,
            leftFlap = leftFlap, rightFlap = rightFlap,
            elevator = elev, rudder = rud, gear = gear,
            propOrSpinner = prop, afterburnerCone = null,
            aileronPivotZ = 0.96f, aileronPivotY = 0.98f,
            flapPivotZ = 0.96f, flapPivotY = 0.95f,
            elevatorPivotZ = 7.1f, elevatorPivotY = 3.38f,
            rudderPivotZ = 7.05f, rudderPivotY = 0.55f,
            propOffsetZ = -2.30f, propOffsetX = 3.35f, propOffsetY = 0.56f,
            afterburnerOffsetZ = 0f,
            livery = livery,
            trafficLod = createCompactTrafficLod(9.1f, 13.5f, highWing = true, twinTail = false),
            propRadius = 1.40f,
            landingLightY = -0.78f, landingLightZ = -4.25f,
            beaconY = 3.50f, beaconZ = 6.55f
        )
    }

    fun createLightJet(): ProceduralAircraftModel {
        val body = MeshBuilder().apply {
            addTaperedCylinderZ(-6.70f, 0.08f, 0.08f, -0.05f, -4.4f, 0.88f, 0.90f, 0f, 16)
            addTaperedCylinderZ(-4.4f, 0.88f, 0.90f, 0f, 2.6f, 0.92f, 0.94f, 0.04f, 16)
            addTaperedCylinderZ(2.6f, 0.92f, 0.94f, 0.04f, 7.0f, 0.20f, 0.28f, 0.30f, 14)
            addProfiledWing(0.55f, 7.90f, -0.35f, 0.34f, -0.95f, 2.15f, 1.15f, 0.14f, -1f)
            addProfiledWing(0.55f, 7.90f, -0.35f, 0.34f, -0.95f, 2.15f, 1.15f, 0.14f, 1f)
            // Winglets elegantes
            addBox(-7.90f, 0.30f, -0.25f, 0.08f, 0.82f, 0.65f)
            addBox(7.90f, 0.30f, -0.25f, 0.08f, 0.82f, 0.65f)
            // Turbinas traseras gemelas
            addTaperedCylinderZ(2.0f, 0.44f, 0.44f, 0.44f, 4.95f, 0.39f, 0.39f, 0.44f, 14, xOff = -1.36f)
            addTaperedCylinderZ(2.0f, 0.44f, 0.44f, 0.44f, 4.95f, 0.39f, 0.39f, 0.44f, 14, xOff = 1.36f)
            addBox(0f, 1.55f, 5.75f, 0.22f, 2.6f, 1.85f)
            addBox(0f, 2.82f, 6.15f, 5.45f, 0.14f, 1.15f)
            addBox(0f, 1.04f, -1.6f, 0.05f, 0.36f, 0.20f)
        }.build()

        val livery = MeshBuilder().apply {
            addBox(-0.93f, 0.05f, -0.3f, 0.04f, 0.18f, 6.6f)
            addBox(0.93f, 0.05f, -0.3f, 0.04f, 0.18f, 6.6f)
        }.build()

        val canopy = MeshBuilder().apply {
            addBox(0f, 0.46f, -3.65f, 1.26f, 0.56f, 1.68f)
            for (z in floatArrayOf(-1.6f, -0.5f, 0.6f, 1.7f)) {
                addBox(-0.92f, 0.26f, z, 0.05f, 0.24f, 0.36f)
                addBox(0.92f, 0.26f, z, 0.05f, 0.24f, 0.36f)
            }
        }.build()

        val leftAil = MeshBuilder().apply { addBox(-5.6f, 0f, 0.18f, 3.4f, 0.08f, 0.38f) }.build()
        val rightAil = MeshBuilder().apply { addBox(5.6f, 0f, 0.18f, 3.4f, 0.08f, 0.38f) }.build()
        val leftFlap = MeshBuilder().apply { addBox(-2.4f, 0f, 0.20f, 2.8f, 0.09f, 0.46f) }.build()
        val rightFlap = MeshBuilder().apply { addBox(2.4f, 0f, 0.20f, 2.8f, 0.09f, 0.46f) }.build()
        val elev = MeshBuilder().apply { addBox(0f, 0f, 0.20f, 4.9f, 0.09f, 0.38f) }.build()
        val rud = MeshBuilder().apply { addBox(0f, 1.2f, 0.26f, 0.12f, 2.25f, 0.52f) }.build()

        val gear = MeshBuilder().apply {
            addGearLeg(0f, -1.72f, -3.8f, 0.30f, 0.24f, 0f, -0.605f, -3.8f, 0.08f, braceTargetX = 0f, braceTargetY = -0.605f, braceTargetZ = -3.25f)
            addGearLeg(-2.15f, -1.72f, 0.35f, 0.38f, 0.28f, -1.96f, -0.585f, 0.35f, 0.095f, braceTargetX = -1.15f, braceTargetY = -0.50f, braceTargetZ = 0.35f)
            addGearLeg(2.15f, -1.72f, 0.35f, 0.38f, 0.28f, 1.96f, -0.585f, 0.35f, 0.095f, braceTargetX = 1.15f, braceTargetY = -0.50f, braceTargetZ = 0.35f)
        }.build()

        return ProceduralAircraftModel(
            fuselage = body, canopy = canopy,
            leftAileron = leftAil, rightAileron = rightAil,
            leftFlap = leftFlap, rightFlap = rightFlap,
            elevator = elev, rudder = rud, gear = gear,
            propOrSpinner = null, afterburnerCone = null,
            aileronPivotZ = 0.92f, aileronPivotY = -0.15f,
            flapPivotZ = 0.92f, flapPivotY = -0.35f,
            elevatorPivotZ = 6.72f, elevatorPivotY = 2.82f,
            rudderPivotZ = 6.65f, rudderPivotY = 0.45f,
            propOffsetZ = 0f, afterburnerOffsetZ = 0f,
            livery = livery,
            trafficLod = createCompactTrafficLod(7.8f, 13.7f, highWing = false, twinTail = false),
            landingLightY = -0.65f, landingLightZ = -4.25f,
            beaconY = 2.95f, beaconZ = 6.15f
        )
    }

    fun createFighter(): ProceduralAircraftModel {
        val body = MeshBuilder().apply {
            addTaperedCylinderZ(-7.45f, 0.04f, 0.04f, -0.04f, -3.6f, 0.70f, 0.56f, 0f, 16)
            addTaperedCylinderZ(-3.6f, 0.70f, 0.56f, 0f, 4.4f, 0.90f, 0.68f, 0f, 16)
            addBox(-1.04f, -0.05f, -0.6f, 0.56f, 0.62f, 4.45f)
            addBox(1.04f, -0.05f, -0.6f, 0.56f, 0.62f, 4.45f)
            addQuad(-0.9f, 0.0f, -1.6f, -5.35f, -0.08f, 2.2f, -5.35f, -0.08f, 3.2f, -0.9f, 0.0f, 3.4f)
            addQuad(-0.9f, 0.08f, -1.6f, -0.9f, 0.08f, 3.4f, -5.35f, 0.0f, 3.2f, -5.35f, 0.0f, 2.2f)
            addQuad(0.9f, 0.0f, -1.6f, 0.9f, 0.0f, 3.4f, 5.35f, -0.08f, 3.2f, 5.35f, -0.08f, 2.2f)
            addQuad(0.9f, 0.08f, -1.6f, 5.35f, 0.0f, 2.2f, 5.35f, 0.0f, 3.2f, 0.9f, 0.08f, 3.4f)
            addBox(0f, 0.08f, -3.1f, 3.65f, 0.08f, 0.72f)
            addBox(-0.92f, 1.1f, 4.2f, 0.14f, 2.1f, 1.8f)
            addBox(0.92f, 1.1f, 4.2f, 0.14f, 2.1f, 1.8f)
            addTaperedCylinderZ(4.4f, 0.66f, 0.58f, 0f, 5.45f, 0.48f, 0.48f, 0f, 14)
            addBox(0f, 0.68f, 1.2f, 0.05f, 0.36f, 0.18f)
        }.build()

        val livery = MeshBuilder().apply {
            addBox(-0.93f, 1.65f, 4.25f, 0.16f, 0.24f, 1.55f)
            addBox(0.93f, 1.65f, 4.25f, 0.16f, 0.24f, 1.55f)
        }.build()

        val canopy = MeshBuilder().apply {
            addTaperedCylinderZ(-4.2f, 0.16f, 0.12f, 0.48f, -2.1f, 0.54f, 0.48f, 0.56f, 14)
            addTaperedCylinderZ(-2.1f, 0.54f, 0.48f, 0.56f, -0.2f, 0.36f, 0.28f, 0.52f, 14)
        }.build()

        val leftAil = MeshBuilder().apply { addBox(-3.6f, 0f, 0.22f, 2.4f, 0.08f, 0.45f) }.build()
        val rightAil = MeshBuilder().apply { addBox(3.6f, 0f, 0.22f, 2.4f, 0.08f, 0.45f) }.build()
        val leftFlap = MeshBuilder().apply { addBox(-1.8f, 0f, 0.24f, 1.5f, 0.08f, 0.48f) }.build()
        val rightFlap = MeshBuilder().apply { addBox(1.8f, 0f, 0.24f, 1.5f, 0.08f, 0.48f) }.build()
        val elev = MeshBuilder().apply { addBox(0f, 0f, 0.22f, 5.6f, 0.08f, 0.72f) }.build()
        val rud = MeshBuilder().apply {
            addBox(-0.92f, 0.85f, 0.26f, 0.10f, 1.8f, 0.46f)
            addBox(0.92f, 0.85f, 0.26f, 0.10f, 1.8f, 0.46f)
        }.build()

        val gear = MeshBuilder().apply {
            addGearLeg(0f, -1.72f, -3.5f, 0.28f, 0.23f, 0f, -0.495f, -3.5f, 0.08f, braceTargetX = 0f, braceTargetY = -0.495f, braceTargetZ = -2.95f)
            addGearLeg(-1.75f, -1.72f, 1.3f, 0.34f, 0.28f, -1.58f, -0.495f, 1.3f, 0.09f, braceTargetX = -0.95f, braceTargetY = -0.35f, braceTargetZ = 1.3f)
            addGearLeg(1.75f, -1.72f, 1.3f, 0.34f, 0.28f, 1.58f, -0.495f, 1.3f, 0.09f, braceTargetX = 0.95f, braceTargetY = -0.35f, braceTargetZ = 1.3f)
        }.build()

        val afterburner = MeshBuilder().apply {
            addTaperedCylinderZ(0f, 0.44f, 0.44f, 0f, 3.8f, 0.04f, 0.04f, 0f, 12)
        }.build()

        return ProceduralAircraftModel(
            fuselage = body, canopy = canopy,
            leftAileron = leftAil, rightAileron = rightAil,
            leftFlap = leftFlap, rightFlap = rightFlap,
            elevator = elev, rudder = rud, gear = gear,
            propOrSpinner = null, afterburnerCone = afterburner,
            aileronPivotZ = 3.25f, aileronPivotY = -0.02f,
            flapPivotZ = 3.35f, flapPivotY = -0.02f,
            elevatorPivotZ = 4.6f, elevatorPivotY = 0.0f,
            rudderPivotZ = 5.05f, rudderPivotY = 0.25f,
            propOffsetZ = 0f, afterburnerOffsetZ = 5.42f,
            livery = livery,
            trafficLod = createCompactTrafficLod(5.3f, 12.8f, highWing = false, twinTail = true),
            landingLightY = -0.58f, landingLightZ = -3.85f,
            beaconY = 2.15f, beaconZ = 4.25f
        )
    }

    fun createStealthFighter(): ProceduralAircraftModel {
        val body = MeshBuilder().apply {
            addTaperedCylinderZ(-7.8f, 0.04f, 0.04f, 0f, -3.4f, 1.15f, 0.48f, 0f, 8)
            addTaperedCylinderZ(-3.4f, 1.15f, 0.48f, 0f, 4.2f, 1.55f, 0.52f, 0f, 8)
            addQuad(-1.1f, -0.06f, -2.1f, -6.2f, -0.08f, 2.0f, -5.8f, -0.08f, 3.6f, -1.1f, -0.06f, 4.0f)
            addQuad(-1.1f, 0.14f, -2.1f, -1.1f, 0.14f, 4.0f, -5.8f, 0.04f, 3.6f, -6.2f, 0.04f, 2.0f)
            addQuad(1.1f, -0.06f, -2.1f, 1.1f, -0.06f, 4.0f, 5.8f, -0.08f, 3.6f, 6.2f, -0.08f, 2.0f)
            addQuad(1.1f, 0.14f, -2.1f, 6.2f, 0.04f, 2.0f, 5.8f, 0.04f, 3.6f, 1.1f, 0.14f, 4.0f)
            addQuad(-1.35f, 0.25f, 2.6f, -2.45f, 1.85f, 4.9f, -2.35f, 1.85f, 5.8f, -1.25f, 0.25f, 4.8f)
            addQuad(-1.25f, 0.25f, 4.8f, -2.35f, 1.85f, 5.8f, -2.45f, 1.85f, 4.9f, -1.35f, 0.25f, 2.6f)
            addQuad(1.35f, 0.25f, 2.6f, 1.25f, 0.25f, 4.8f, 2.35f, 1.85f, 5.8f, 2.45f, 1.85f, 4.9f)
            addQuad(1.25f, 0.25f, 4.8f, 1.35f, 0.25f, 2.6f, 2.45f, 1.85f, 4.9f, 2.35f, 1.85f, 5.8f)
            addTaperedCylinderZ(4.1f, 0.44f, 0.34f, 0f, 5.3f, 0.38f, 0.28f, 0f, 10, xOff = -0.68f)
            addTaperedCylinderZ(4.1f, 0.44f, 0.34f, 0f, 5.3f, 0.38f, 0.28f, 0f, 10, xOff = 0.68f)
        }.build()

        val canopy = MeshBuilder().apply {
            addTaperedCylinderZ(-4.5f, 0.16f, 0.10f, 0.42f, -2.2f, 0.62f, 0.44f, 0.52f, 12)
            addTaperedCylinderZ(-2.2f, 0.62f, 0.44f, 0.52f, -0.1f, 0.42f, 0.24f, 0.46f, 12)
        }.build()

        val leftAil = MeshBuilder().apply { addBox(-4.2f, 0f, 0.22f, 2.6f, 0.08f, 0.44f) }.build()
        val rightAil = MeshBuilder().apply { addBox(4.2f, 0f, 0.22f, 2.6f, 0.08f, 0.44f) }.build()
        val leftFlap = MeshBuilder().apply { addBox(-2.1f, 0f, 0.24f, 1.7f, 0.08f, 0.48f) }.build()
        val rightFlap = MeshBuilder().apply { addBox(2.1f, 0f, 0.24f, 1.7f, 0.08f, 0.48f) }.build()
        val elev = MeshBuilder().apply { addBox(0f, 0f, 0.22f, 5.8f, 0.08f, 0.68f) }.build()
        val rud = MeshBuilder().apply {
            addBox(-1.9f, 0.9f, 0.22f, 0.10f, 1.45f, 0.40f)
            addBox(1.9f, 0.9f, 0.22f, 0.10f, 1.45f, 0.40f)
        }.build()
        val gear = MeshBuilder().apply {
            addGearLeg(0f, -1.78f, -3.7f, 0.28f, 0.23f, 0f, -0.535f, -3.7f, 0.08f, braceTargetX = 0f, braceTargetY = -0.535f, braceTargetZ = -3.15f)
            addGearLeg(-2.0f, -1.78f, 1.4f, 0.34f, 0.28f, -1.82f, -0.535f, 1.4f, 0.09f, braceTargetX = -1.05f, braceTargetY = -0.36f, braceTargetZ = 1.4f)
            addGearLeg(2.0f, -1.78f, 1.4f, 0.34f, 0.28f, 1.82f, -0.535f, 1.4f, 0.09f, braceTargetX = 1.05f, braceTargetY = -0.36f, braceTargetZ = 1.4f)
        }.build()
        val afterburner = MeshBuilder().apply {
            addTaperedCylinderZ(0f, 0.36f, 0.28f, 0f, 3.9f, 0.04f, 0.04f, 0f, 10)
        }.build()

        return ProceduralAircraftModel(
            fuselage = body, canopy = canopy,
            leftAileron = leftAil, rightAileron = rightAil,
            leftFlap = leftFlap, rightFlap = rightFlap,
            elevator = elev, rudder = rud, gear = gear,
            propOrSpinner = null, afterburnerCone = afterburner,
            aileronPivotZ = 3.55f, aileronPivotY = -0.02f,
            flapPivotZ = 3.70f, flapPivotY = -0.02f,
            elevatorPivotZ = 4.5f, elevatorPivotY = 0.02f,
            rudderPivotZ = 5.2f, rudderPivotY = 0.22f,
            propOffsetZ = 0f, afterburnerOffsetZ = 5.28f, afterburnerOffsetX = 0.68f,
            trafficLod = createCompactTrafficLod(6.2f, 13.0f, highWing = false, twinTail = true),
            landingLightY = -0.52f, landingLightZ = -4.1f,
            beaconY = 1.90f, beaconZ = 5.10f
        )
    }
}
