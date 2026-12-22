package com.example.physics

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Utilidades matemáticas 3D mutables para evitar asignaciones de memoria
 * dentro del ciclo de física de 120 Hz y del hilo de render OpenGL.
 */
class Vec3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
    fun set(nx: Float, ny: Float, nz: Float): Vec3 {
        x = nx; y = ny; z = nz; return this
    }

    fun set(other: Vec3): Vec3 {
        x = other.x; y = other.y; z = other.z; return this
    }

    fun addScaled(other: Vec3, scale: Float): Vec3 {
        x += other.x * scale
        y += other.y * scale
        z += other.z * scale
        return this
    }

    fun scale(s: Float): Vec3 {
        x *= s; y *= s; z *= s; return this
    }

    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z

    fun lengthSq(): Float = x * x + y * y + z * z

    fun length(): Float = sqrt(lengthSq())

    fun normalize(): Vec3 {
        val len = length()
        if (len > 1e-6f) {
            val inv = 1f / len
            x *= inv; y *= inv; z *= inv
        }
        return this
    }

    fun crossTo(b: Vec3, out: Vec3): Vec3 {
        val cx = y * b.z - z * b.y
        val cy = z * b.x - x * b.z
        val cz = x * b.y - y * b.x
        return out.set(cx, cy, cz)
    }

    fun lerpTo(target: Vec3, alpha: Float, out: Vec3): Vec3 {
        return out.set(
            x + (target.x - x) * alpha,
            y + (target.y - y) * alpha,
            z + (target.z - z) * alpha
        )
    }
}

/**
 * Cuaternión unitario (x, y, z, w). Convención de la aeronave:
 * +X = derecha, +Y = arriba, -Z = adelante (estándar OpenGL).
 */
class Quat(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f, var w: Float = 1f) {
    fun set(nx: Float, ny: Float, nz: Float, nw: Float): Quat {
        x = nx; y = ny; z = nz; w = nw; return this
    }

    fun set(other: Quat): Quat {
        x = other.x; y = other.y; z = other.z; w = other.w; return this
    }

    fun setFromEulerYXZ(yawRad: Float, pitchRad: Float, rollRad: Float): Quat {
        val hy = yawRad * 0.5f
        val hp = pitchRad * 0.5f
        val hr = rollRad * 0.5f
        val cy = cos(hy); val sy = sin(hy)
        val cp = cos(hp); val sp = sin(hp)
        val cr = cos(hr); val sr = sin(hr)

        // Rotación Y (heading) * X (pitch) * Z (roll)
        w = cy * cp * cr + sy * sp * sr
        x = cy * sp * cr + sy * cp * sr
        y = sy * cp * cr - cy * sp * sr
        z = cy * cp * sr - sy * sp * cr
        return normalize()
    }

    fun normalize(): Quat {
        val len = sqrt(x * x + y * y + z * z + w * w)
        if (len > 1e-6f) {
            val inv = 1f / len
            x *= inv; y *= inv; z *= inv; w *= inv
        } else {
            x = 0f; y = 0f; z = 0f; w = 1f
        }
        return this
    }

    /** Integra velocidad angular local (rad/s) usando paso dt. */
    fun integrateLocalOmega(wx: Float, wy: Float, wz: Float, dt: Float): Quat {
        val half = 0.5f * dt
        val qx = x; val qy = y; val qz = z; val qw = w
        val dx = (qw * wx + qy * wz - qz * wy) * half
        val dy = (qw * wy + qz * wx - qx * wz) * half
        val dz = (qw * wz + qx * wy - qy * wx) * half
        val dw = (-qx * wx - qy * wy - qz * wz) * half
        x = qx + dx; y = qy + dy; z = qz + dz; w = qw + dw
        return normalize()
    }

    /** Transforma vector desde espacio local de la aeronave al espacio mundo. */
    fun rotateToWorld(vx: Float, vy: Float, vz: Float, out: Vec3): Vec3 {
        val tx = 2f * (y * vz - z * vy)
        val ty = 2f * (z * vx - x * vz)
        val tz = 2f * (x * vy - y * vx)
        return out.set(
            vx + w * tx + (y * tz - z * ty),
            vy + w * ty + (z * tx - x * tz),
            vz + w * tz + (x * ty - y * tx)
        )
    }

    /** Transforma vector desde espacio mundo al espacio local de la aeronave. */
    fun rotateToLocal(vx: Float, vy: Float, vz: Float, out: Vec3): Vec3 {
        val ix = -x; val iy = -y; val iz = -z
        val tx = 2f * (iy * vz - iz * vy)
        val ty = 2f * (iz * vx - ix * vz)
        val tz = 2f * (ix * vy - iy * vx)
        return out.set(
            vx + w * tx + (iy * tz - iz * ty),
            vy + w * ty + (iz * tx - ix * tz),
            vz + w * tz + (ix * ty - iy * tx)
        )
    }

    /** Escribe matriz de rotación 4x4 column-major (OpenGL). */
    fun toMatrix4(m: FloatArray, offset: Int = 0) {
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z

        m[offset + 0] = 1f - 2f * (yy + zz)
        m[offset + 1] = 2f * (xy + wz)
        m[offset + 2] = 2f * (xz - wy)
        m[offset + 3] = 0f

        m[offset + 4] = 2f * (xy - wz)
        m[offset + 5] = 1f - 2f * (xx + zz)
        m[offset + 6] = 2f * (yz + wx)
        m[offset + 7] = 0f

        m[offset + 8] = 2f * (xz + wy)
        m[offset + 9] = 2f * (yz - wx)
        m[offset + 10] = 1f - 2f * (xx + yy)
        m[offset + 11] = 0f

        m[offset + 12] = 0f
        m[offset + 13] = 0f
        m[offset + 14] = 0f
        m[offset + 15] = 1f
    }

    fun slerpTo(target: Quat, alpha: Float, out: Quat): Quat {
        var tx = target.x; var ty = target.y; var tz = target.z; var tw = target.w
        var dot = x * tx + y * ty + z * tz + w * tw
        if (dot < 0f) {
            dot = -dot; tx = -tx; ty = -ty; tz = -tz; tw = -tw
        }
        val k0: Float
        val k1: Float
        if (dot > 0.9995f) {
            k0 = 1f - alpha
            k1 = alpha
        } else {
            val theta = acos(dot.coerceIn(-1f, 1f))
            val invSin = 1f / sin(theta)
            k0 = sin((1f - alpha) * theta) * invSin
            k1 = sin(alpha * theta) * invSin
        }
        return out.set(
            x * k0 + tx * k1,
            y * k0 + ty * k1,
            z * k0 + tz * k1,
            w * k0 + tw * k1
        ).normalize()
    }

    /** Devuelve heading en grados [0..360) donde 0 = Norte (-Z), 90 = Este (+X). */
    fun headingDeg(tmp: Vec3): Float {
        rotateToWorld(0f, 0f, -1f, tmp)
        val deg = Math.toDegrees(atan2(tmp.x.toDouble(), -tmp.z.toDouble())).toFloat()
        return ((deg % 360f) + 360f) % 360f
    }

    fun pitchDeg(tmp: Vec3): Float {
        rotateToWorld(0f, 0f, -1f, tmp)
        return Math.toDegrees(asin(tmp.y.coerceIn(-1f, 1f).toDouble())).toFloat()
    }

    fun rollDeg(tmpRight: Vec3, tmpUp: Vec3): Float {
        rotateToWorld(1f, 0f, 0f, tmpRight)
        rotateToWorld(0f, 1f, 0f, tmpUp)
        return Math.toDegrees(atan2(-tmpRight.y.toDouble(), tmpUp.y.toDouble())).toFloat()
    }

    fun absDot(other: Quat): Float = abs(x * other.x + y * other.y + z * other.z + w * other.w)
}

/** Utilidad para frustum culling por 6 planos (ax + by + cz + d >= 0 adentro). */
class Frustum {
    private val planes = FloatArray(24)

    fun extractFromViewProj(vp: FloatArray) {
        // Left
        setPlane(0, vp[3] + vp[0], vp[7] + vp[4], vp[11] + vp[8], vp[15] + vp[12])
        // Right
        setPlane(1, vp[3] - vp[0], vp[7] - vp[4], vp[11] - vp[8], vp[15] - vp[12])
        // Bottom
        setPlane(2, vp[3] + vp[1], vp[7] + vp[5], vp[11] + vp[9], vp[15] + vp[13])
        // Top
        setPlane(3, vp[3] - vp[1], vp[7] - vp[5], vp[11] - vp[9], vp[15] - vp[13])
        // Near
        setPlane(4, vp[3] + vp[2], vp[7] + vp[6], vp[11] + vp[10], vp[15] + vp[14])
        // Far
        setPlane(5, vp[3] - vp[2], vp[7] - vp[6], vp[11] - vp[10], vp[15] - vp[14])
    }

    private fun setPlane(i: Int, a: Float, b: Float, c: Float, d: Float) {
        val len = sqrt(a * a + b * b + c * c)
        val inv = if (len > 1e-6f) 1f / len else 1f
        val o = i * 4
        planes[o] = a * inv
        planes[o + 1] = b * inv
        planes[o + 2] = c * inv
        planes[o + 3] = d * inv
    }

    fun isSphereVisible(cx: Float, cy: Float, cz: Float, radius: Float): Boolean {
        for (i in 0 until 6) {
            val o = i * 4
            val dist = planes[o] * cx + planes[o + 1] * cy + planes[o + 2] * cz + planes[o + 3]
            if (dist < -radius) return false
        }
        return true
    }

    fun isAabbVisible(
        minX: Float,
        minY: Float,
        minZ: Float,
        maxX: Float,
        maxY: Float,
        maxZ: Float
    ): Boolean {
        for (i in 0 until 6) {
            val o = i * 4
            val a = planes[o]
            val b = planes[o + 1]
            val c = planes[o + 2]
            val d = planes[o + 3]
            val px = if (a >= 0f) maxX else minX
            val py = if (b >= 0f) maxY else minY
            val pz = if (c >= 0f) maxZ else minZ
            if (a * px + b * py + c * pz + d < 0f) return false
        }
        return true
    }
}
