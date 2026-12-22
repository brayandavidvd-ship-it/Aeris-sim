package com.example.world

import kotlin.math.floor

/**
 * Generador determinista de ruido Simplex/Value gradiente 2D + fBm en CPU.
 * Sin asignaciones por llamada, seguro para ejecutarse en hilos de fondo.
 */
object SimplexNoise {
    private val perm = IntArray(512)
    private val gradX = floatArrayOf(1f, -1f, 1f, -1f, 1f, -1f, 0f, 0f, 0.707f, -0.707f, 0.707f, -0.707f)
    private val gradY = floatArrayOf(0f, 0f, 0f, 0f, 1f, -1f, 1f, -1f, 0.707f, 0.707f, -0.707f, 0.707f)

    init {
        val base = IntArray(256) { it }
        var seed = 13374209L
        for (i in 255 downTo 1) {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            val j = ((seed ushr 33) % (i + 1).toLong()).toInt()
            val tmp = base[i]; base[i] = base[j]; base[j] = tmp
        }
        for (i in 0 until 512) {
            perm[i] = base[i and 255]
        }
    }

    private fun fade(t: Float): Float = t * t * t * (t * (t * 6f - 15f) + 10f)

    private fun grad(hash: Int, x: Float, y: Float): Float {
        val h = hash % 12
        return gradX[h] * x + gradY[h] * y
    }

    fun noise2D(x: Float, y: Float): Float {
        val xi = floor(x).toInt() and 255
        val yi = floor(y).toInt() and 255
        val xf = x - floor(x)
        val yf = y - floor(y)
        val u = fade(xf)
        val v = fade(yf)

        val aa = perm[perm[xi] + yi]
        val ab = perm[perm[xi] + yi + 1]
        val ba = perm[perm[xi + 1] + yi]
        val bb = perm[perm[xi + 1] + yi + 1]

        val x1 = grad(aa, xf, yf) + u * (grad(ba, xf - 1f, yf) - grad(aa, xf, yf))
        val x2 = grad(ab, xf, yf - 1f) + u * (grad(bb, xf - 1f, yf - 1f) - grad(ab, xf, yf - 1f))
        return x1 + v * (x2 - x1)
    }

    fun fbm(x: Float, y: Float, octaves: Int, lacunarity: Float = 2.05f, gain: Float = 0.5f): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        for (i in 0 until octaves) {
            sum += noise2D(x * freq, y * freq) * amp
            norm += amp
            freq *= lacunarity
            amp *= gain
        }
        return if (norm > 0f) sum / norm else 0f
    }

    /** Ruido en crestas (ridged multifractal) ideal para picos montañosos alpinos. */
    fun ridgedFbm(x: Float, y: Float, octaves: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        for (i in 0 until octaves) {
            val n = 1f - kotlin.math.abs(noise2D(x * freq, y * freq))
            sum += n * n * amp
            norm += amp
            freq *= 2.1f
            amp *= 0.5f
        }
        return if (norm > 0f) sum / norm else 0f
    }
}
