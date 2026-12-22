package com.example.render

import android.opengl.GLES30
import android.util.Log

/**
 * Wrapper seguro para programas de shaders GLSL ES 3.0 con caché de ubicaciones uniform.
 */
class ShaderProgram(
    private val name: String,
    vertexSource: String,
    fragmentSource: String
) {
    val programId: Int
    private val uniformCache = HashMap<String, Int>(24)

    init {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        val id = GLES30.glCreateProgram()
        GLES30.glAttachShader(id, vs)
        GLES30.glAttachShader(id, fs)
        GLES30.glLinkProgram(id)

        val status = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(id)
            GLES30.glDeleteProgram(id)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            Log.e("ShaderProgram", "Error al enlazar $name: $log")
            throw RuntimeException("Error de enlace GLSL ($name): $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        programId = id
    }

    fun use() {
        GLES30.glUseProgram(programId)
    }

    fun uniform(name: String): Int {
        val cached = uniformCache[name]
        if (cached != null) return cached
        val loc = GLES30.glGetUniformLocation(programId, name)
        uniformCache[name] = loc
        return loc
    }

    fun delete() {
        GLES30.glDeleteProgram(programId)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            Log.e("ShaderProgram", "Error al compilar $name ($type): $log")
            throw RuntimeException("Error de compilación GLSL ($name): $log")
        }
        return shader
    }
}
