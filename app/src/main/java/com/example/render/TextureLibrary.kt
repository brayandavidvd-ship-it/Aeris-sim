package com.example.render

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Log
import java.io.IOException

/**
 * Carga y administra de forma segura las 7 texturas CC0 en OpenGL ES 3.0 desde
 * `assets/textures/`. Incluye downscaling seguro para proteger VRAM, mipmaps,
 * filtro anisotrópico opcional, fallback 1×1 sin fallos y recarga limpia tras
 * pérdida de contexto EGL.
 */
class TextureLibrary(context: Context) {

    private val appContext: Context = context.applicationContext
    private val isLowRamDevice: Boolean = runCatching {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isLowRamDevice == true
    }.getOrDefault(false)

    var runwayAsphaltTex: Int = 0
        private set
    var hangarConcreteTex: Int = 0
        private set
    var hangarWallsTex: Int = 0
        private set
    var terrainGrassTex: Int = 0
        private set
    var terrainRockTex: Int = 0
        private set
    var terrainSnowTex: Int = 0
        private set
    var aircraftMetalTex: Int = 0
        private set

    private var loadedLowRes: Boolean? = null
    private var loadedAniso: Float = 1f
    private var anisoChecked: Boolean = false
    private var anisoSupported: Boolean = false
    private var maxGpuAniso: Float = 1f

    /**
     * Invalida los identificadores anteriores sin llamar a glDeleteTextures
     * (seguro tras pérdida de contexto EGL) y recarga las 7 texturas.
     */
    fun loadAllAfterContextCreated(useLowRes: Boolean, requestedAniso: Float) {
        resetIdsOnly()
        checkAnisotropySupport()
        val effectiveLowRes = useLowRes || isLowRamDevice
        val maxDim = if (effectiveLowRes) 512 else 1024
        val aniso = clampAniso(requestedAniso)

        runwayAsphaltTex = loadTextureFromAssets(TEX_RUNWAY_ASPHALT, maxDim, aniso)
        hangarConcreteTex = loadTextureFromAssets(TEX_HANGAR_CONCRETE, maxDim, aniso)
        hangarWallsTex = loadTextureFromAssets(TEX_HANGAR_WALLS, maxDim, aniso)
        terrainGrassTex = loadTextureFromAssets(TEX_TERRAIN_GRASS, maxDim, aniso)
        terrainRockTex = loadTextureFromAssets(TEX_TERRAIN_ROCK, maxDim, aniso)
        terrainSnowTex = loadTextureFromAssets(TEX_TERRAIN_SNOW, maxDim, aniso)
        aircraftMetalTex = loadTextureFromAssets(TEX_AIRCRAFT_METAL, maxDim, aniso)

        loadedLowRes = effectiveLowRes
        loadedAniso = aniso
    }

    /**
     * Actualiza resolución o filtro anisotrópico en tiempo de ejecución desde el hilo GL
     * cuando el usuario cambia el perfil gráfico (Bajo ↔ Medio/Alto/Ultra).
     */
    fun syncQualityIfNeeded(useLowRes: Boolean, requestedAniso: Float) {
        val effectiveLowRes = useLowRes || isLowRamDevice
        val targetAniso = clampAniso(requestedAniso)

        if (loadedLowRes == null) {
            loadAllAfterContextCreated(useLowRes, requestedAniso)
            return
        }
        if (loadedLowRes != effectiveLowRes) {
            deleteValidTextures()
            loadAllAfterContextCreated(useLowRes, requestedAniso)
            return
        }
        if (kotlin.math.abs(loadedAniso - targetAniso) > 0.1f) {
            applyAnisotropyToAll(targetAniso)
            loadedAniso = targetAniso
        }
    }

    fun releaseOnGlThread() {
        deleteValidTextures()
        loadedLowRes = null
    }

    private fun resetIdsOnly() {
        runwayAsphaltTex = 0
        hangarConcreteTex = 0
        hangarWallsTex = 0
        terrainGrassTex = 0
        terrainRockTex = 0
        terrainSnowTex = 0
        aircraftMetalTex = 0
    }

    private fun deleteValidTextures() {
        val ids = intArrayOf(
            runwayAsphaltTex,
            hangarConcreteTex,
            hangarWallsTex,
            terrainGrassTex,
            terrainRockTex,
            terrainSnowTex,
            aircraftMetalTex
        )
        for (id in ids) {
            if (id != 0) {
                GLES30.glDeleteTextures(1, intArrayOf(id), 0)
            }
        }
        resetIdsOnly()
    }

    private fun checkAnisotropySupport() {
        if (anisoChecked) return
        anisoChecked = true
        val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        anisoSupported = exts.contains("GL_EXT_texture_filter_anisotropic") ||
            exts.contains("EXT_texture_filter_anisotropic")
        if (anisoSupported) {
            val maxBuf = FloatArray(1)
            GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, maxBuf, 0)
            maxGpuAniso = maxBuf[0].coerceAtLeast(1f)
        } else {
            maxGpuAniso = 1f
        }
    }

    private fun clampAniso(requested: Float): Float =
        if (anisoSupported && requested > 1f) requested.coerceIn(1f, maxGpuAniso) else 1f

    private fun applyAnisotropyToAll(aniso: Float) {
        if (!anisoSupported) return
        val ids = intArrayOf(
            runwayAsphaltTex,
            hangarConcreteTex,
            hangarWallsTex,
            terrainGrassTex,
            terrainRockTex,
            terrainSnowTex,
            aircraftMetalTex
        )
        for (id in ids) {
            if (id != 0) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
                GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, aniso)
            }
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun loadTextureFromAssets(fileName: String, maxDim: Int, aniso: Float): Int {
        val assetPath = "textures/$fileName"
        val bitmap = decodeScaledBitmap(assetPath, maxDim)
        if (bitmap == null) {
            Log.w(TAG, "No se pudo cargar '$assetPath'. Usando textura fallback 1×1 neutra.")
            return uploadFallbackTexture()
        }
        return try {
            val id = uploadBitmapToGl(bitmap, aniso)
            Log.i(TAG, "Cargada '$fileName' ${bitmap.width}x${bitmap.height} aniso=$aniso")
            id
        } catch (t: Throwable) {
            Log.w(TAG, "Error subiendo '$assetPath' a OpenGL: ${t.message}. Usando fallback 1×1.")
            uploadFallbackTexture()
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private fun decodeScaledBitmap(assetPath: String, maxDim: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            inScaled = false
        }
        try {
            appContext.assets.open(assetPath).use { input ->
                BitmapFactory.decodeStream(input, null, boundsOpts)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Asset no encontrado: $assetPath (${e.message})")
            return null
        }

        val srcW = boundsOpts.outWidth
        val srcH = boundsOpts.outHeight
        if (srcW <= 0 || srcH <= 0) {
            Log.w(TAG, "Dimensiones inválidas en $assetPath: ${srcW}x${srcH}")
            return null
        }

        var sampleSize = 1
        while ((srcW / sampleSize) > maxDim * 2 || (srcH / sampleSize) > maxDim * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = sampleSize
        }

        val decoded = try {
            appContext.assets.open(assetPath).use { input ->
                BitmapFactory.decodeStream(input, null, decodeOpts)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Fallo al decodificar $assetPath: ${t.message}")
            return null
        } ?: return null

        val w = decoded.width
        val h = decoded.height
        if (w <= maxDim && h <= maxDim) return decoded

        val scale = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        if (scaled !== decoded && !decoded.isRecycled) {
            decoded.recycle()
        }
        return scaled
    }

    private fun uploadBitmapToGl(bitmap: Bitmap, aniso: Float): Int {
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        if (texId == 0) return 0

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR_MIPMAP_LINEAR
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)

        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)

        if (anisoSupported && aniso > 1f) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, aniso)
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId
    }

    private fun uploadFallbackTexture(): Int {
        val fallback = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        return try {
            fallback.setPixel(0, 0, 0xFFE6E6E6.toInt())
            uploadBitmapToGl(fallback, 1f)
        } finally {
            if (!fallback.isRecycled) fallback.recycle()
        }
    }

    companion object {
        private const val TAG = "TextureLibrary"
        private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
        private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF

        const val TEX_RUNWAY_ASPHALT = "runway_asphalt.jpg"
        const val TEX_HANGAR_CONCRETE = "hangar_concrete.jpg"
        const val TEX_HANGAR_WALLS = "hangar_walls.jpg"
        const val TEX_TERRAIN_GRASS = "terrain_grass.jpg"
        const val TEX_TERRAIN_ROCK = "terrain_rock.jpg"
        const val TEX_TERRAIN_SNOW = "terrain_snow.jpg"
        const val TEX_AIRCRAFT_METAL = "aircraft_metal.jpg"
    }
}
