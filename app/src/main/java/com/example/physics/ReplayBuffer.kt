package com.example.physics

/**
 * Buffer circular preasignado para repeticiones cinemáticas y render de trayectoria 3D.
 * Almacena ~60 segundos de vuelo a 20 Hz sin crear objetos durante el vuelo.
 */
class ReplayBuffer(private val capacity: Int = 1200) {
    class Frame {
        var timeSec = 0f
        var x = 0f; var y = 0f; var z = 0f
        var qx = 0f; var qy = 0f; var qz = 0f; var qw = 1f
        var aileron = 0f; var elevator = 0f; var rudder = 0f
        var flaps = 0f; var gear = 1f; var afterburner = 0f
        var propAngle = 0f
        var airspeedMs = 0f
        var altitudeM = 0f
        var headingDeg = 0f
    }

    private val frames = Array(capacity) { Frame() }
    private var writeIndex = 0
    private var count = 0
    private var recordAccum = 0f
    private var elapsed = 0f

    // Arreglo preasignado de vértices XYZ para dibujar la estela de trayectoria 3D
    val pathVertices = FloatArray(capacity * 3)
    var pathVertexCount = 0
        private set

    fun clear() {
        writeIndex = 0
        count = 0
        recordAccum = 0f
        elapsed = 0f
        pathVertexCount = 0
    }

    fun sample(state: FlightState, dt: Float) {
        elapsed += dt
        recordAccum += dt
        if (recordAccum < 0.05f) return
        recordAccum -= 0.05f

        val f = frames[writeIndex]
        f.timeSec = elapsed
        f.x = state.position.x
        f.y = state.position.y
        f.z = state.position.z
        f.qx = state.orientation.x
        f.qy = state.orientation.y
        f.qz = state.orientation.z
        f.qw = state.orientation.w
        f.aileron = state.aileron
        f.elevator = state.elevator
        f.rudder = state.rudder
        f.flaps = state.flaps
        f.gear = state.gearPosition
        f.afterburner = state.afterburner
        f.propAngle = state.propAngleRad
        f.airspeedMs = state.airspeedMs
        f.altitudeM = state.position.y
        f.headingDeg = state.headingDeg

        writeIndex = (writeIndex + 1) % capacity
        if (count < capacity) count++
    }

    fun size(): Int = count

    fun getFrame(logicalIndex: Int): Frame {
        val safe = logicalIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
        val idx = if (count < capacity) safe else (writeIndex + safe) % capacity
        return frames[idx]
    }

    fun applyFrame(progress: Float, outState: FlightState) {
        if (count == 0) return
        val floatIdx = (progress.coerceIn(0f, 1f) * (count - 1))
        val i0 = floatIdx.toInt()
        val i1 = (i0 + 1).coerceAtMost(count - 1)
        val frac = floatIdx - i0
        val a = getFrame(i0)
        val b = getFrame(i1)

        outState.position.set(
            a.x + (b.x - a.x) * frac,
            a.y + (b.y - a.y) * frac,
            a.z + (b.z - a.z) * frac
        )
        outState.orientation.set(a.qx, a.qy, a.qz, a.qw)
        val qNext = Quat(b.qx, b.qy, b.qz, b.qw)
        outState.orientation.slerpTo(qNext, frac, outState.orientation)
        outState.aileron = a.aileron + (b.aileron - a.aileron) * frac
        outState.elevator = a.elevator + (b.elevator - a.elevator) * frac
        outState.rudder = a.rudder + (b.rudder - a.rudder) * frac
        outState.flaps = a.flaps + (b.flaps - a.flaps) * frac
        outState.gearPosition = a.gear + (b.gear - a.gear) * frac
        outState.afterburner = a.afterburner + (b.afterburner - a.afterburner) * frac
        outState.propAngleRad = a.propAngle + (b.propAngle - a.propAngle) * frac
        outState.airspeedMs = a.airspeedMs + (b.airspeedMs - a.airspeedMs) * frac
        outState.headingDeg = a.headingDeg
    }

    /** Reconstruye los vértices XYZ de la trayectoria 3D para OpenGL. */
    fun rebuildPathVertices() {
        var o = 0
        for (i in 0 until count) {
            val f = getFrame(i)
            pathVertices[o++] = f.x
            pathVertices[o++] = f.y
            pathVertices[o++] = f.z
        }
        pathVertexCount = count
    }
}
