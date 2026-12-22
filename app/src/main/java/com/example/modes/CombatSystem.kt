package com.example.modes

import com.example.physics.FlightState
import com.example.physics.Vec3
import com.example.world.Airfield
import com.example.world.WorldAirfields
import com.example.world.WorldTerrainSampler
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class TargetKind(val label: String, val points: Int, val hitRadiusM: Float) {
    DRONE("DRON", 80, 26f),
    BALLOON("GLOBO", 50, 30f),
    GROUND("BALIZA", 65, 28f)
}

class CombatTarget(
    val id: Int,
    val kind: TargetKind,
    var x: Float,
    var y: Float,
    var z: Float,
    val orbitCenterX: Float,
    val orbitCenterZ: Float,
    val orbitRadiusM: Float,
    val baseAltM: Float,
    var phaseRad: Float,
    val speedRadPerSec: Float,
    var active: Boolean = true,
    var respawnTimerSec: Float = 0f
)

class TracerBolt(
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var vz: Float = 0f,
    var lifeSec: Float = 0f,
    var active: Boolean = false
)

class GuidedMissile(
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var vz: Float = 0f,
    var targetId: Int = -1,
    var lifeSec: Float = 0f,
    var active: Boolean = false
)

/**
 * Sistema independiente de modo Combate (solo cazas, blancos de entrenamiento sin violencia):
 * - Drones y globos en patrulla + balizas terrestres.
 * - Cañón automático (munición infinita) con trazadoras sutiles.
 * - Misil guiado ligero (munición infinita con recarga breve).
 */
class CombatSystem {
    val targets = ArrayList<CombatTarget>(16)
    val tracers = Array(40) { TracerBolt() }
    val missiles = Array(6) { GuidedMissile() }

    private var tracerCursor = 0
    private var missileCursor = 0
    private var cannonCooldownSec = 0f
    private var missileCooldownSec = 0f
    private val missileReloadDurationSec = 1.6f

    var active = false
        private set
    var kills = 0
        private set
    var score = 0
        private set
    var wave = 1
        private set
    var lockedTargetId = -1
        private set
    var pendingPointsAward = 0
    var pendingHitEvent = false
    var pendingCannonEvent = false
    var pendingMissileEvent = false
    var lastHitLabel: String? = null

    private val tmpForward = Vec3()
    private val tmpToTarget = Vec3()

    val missileCooldownPct: Float
        get() = (1f - (missileCooldownSec / missileReloadDurationSec)).coerceIn(0f, 1f)

    fun start(centerAirfield: Airfield = WorldAirfields.costaSur) {
        active = true
        kills = 0
        score = 0
        wave = 1
        lockedTargetId = -1
        cannonCooldownSec = 0f
        missileCooldownSec = 0f
        pendingPointsAward = 0
        pendingHitEvent = false
        lastHitLabel = null
        for (t in tracers) t.active = false
        for (m in missiles) m.active = false
        spawnWave(centerAirfield.centerX, centerAirfield.centerZ, centerAirfield.elevationM)
    }

    fun stop() {
        active = false
        targets.clear()
        for (t in tracers) t.active = false
        for (m in missiles) m.active = false
        lockedTargetId = -1
    }

    private fun spawnWave(cx: Float, cz: Float, elev: Float) {
        targets.clear()
        var id = 1
        // 4 Drones en patrulla circular amplia
        for (i in 0 until 4) {
            val angle = i * (PI.toFloat() * 0.5f)
            val rad = 1150f + i * 260f
            val alt = elev + 220f + (i % 3) * 110f
            targets.add(
                CombatTarget(
                    id = id++,
                    kind = TargetKind.DRONE,
                    x = cx + cos(angle) * rad,
                    y = alt,
                    z = cz - 1400f + sin(angle) * rad,
                    orbitCenterX = cx,
                    orbitCenterZ = cz - 1400f,
                    orbitRadiusM = rad,
                    baseAltM = alt,
                    phaseRad = angle,
                    speedRadPerSec = 0.085f + (i % 2) * 0.03f
                )
            )
        }
        // 4 Globos de calibración lentos a diferentes alturas
        for (i in 0 until 4) {
            val angle = i * (PI.toFloat() * 0.5f) + 0.42f
            val rad = 850f + i * 320f
            val alt = elev + 140f + i * 65f
            targets.add(
                CombatTarget(
                    id = id++,
                    kind = TargetKind.BALLOON,
                    x = cx + cos(angle) * rad,
                    y = alt,
                    z = cz - 1200f + sin(angle) * rad,
                    orbitCenterX = cx,
                    orbitCenterZ = cz - 1200f,
                    orbitRadiusM = rad,
                    baseAltM = alt,
                    phaseRad = angle,
                    speedRadPerSec = 0.018f
                )
            )
        }
        // 3 Balizas terrestres sobre la zona despejada
        val offsets = arrayOf(
            Pair(-620f, -1100f),
            Pair(740f, -1550f),
            Pair(180f, -2350f)
        )
        for ((ox, oz) in offsets) {
            val tx = cx + ox
            val tz = cz + oz
            val ty = WorldTerrainSampler.getSafeSurfaceHeight(tx, tz) + 8f
            targets.add(
                CombatTarget(
                    id = id++,
                    kind = TargetKind.GROUND,
                    x = tx,
                    y = ty,
                    z = tz,
                    orbitCenterX = tx,
                    orbitCenterZ = tz,
                    orbitRadiusM = 0f,
                    baseAltM = ty,
                    phaseRad = 0f,
                    speedRadPerSec = 0f
                )
            )
        }
    }

    fun consumePendingPoints(): Int {
        val p = pendingPointsAward
        pendingPointsAward = 0
        return p
    }

    fun update(state: FlightState, cannonHeld: Boolean, dt: Float) {
        if (!active) return
        pendingHitEvent = false
        pendingCannonEvent = false
        pendingMissileEvent = false

        cannonCooldownSec = (cannonCooldownSec - dt).coerceAtLeast(0f)
        missileCooldownSec = (missileCooldownSec - dt).coerceAtLeast(0f)

        state.orientation.rotateToWorld(0f, 0f, -1f, tmpForward)

        // 1. Patrulla de blancos y selección de blocaje frontal
        var activeCount = 0
        var bestLockId = -1
        var bestScore = -1f
        for (i in targets.indices) {
            val t = targets[i]
            if (!t.active) {
                t.respawnTimerSec -= dt
                if (t.respawnTimerSec <= 0f) {
                    t.active = true
                } else continue
            }
            activeCount++
            if (t.orbitRadiusM > 1f) {
                t.phaseRad = (t.phaseRad + t.speedRadPerSec * dt) % (PI.toFloat() * 2f)
                t.x = t.orbitCenterX + cos(t.phaseRad) * t.orbitRadiusM
                t.z = t.orbitCenterZ + sin(t.phaseRad) * t.orbitRadiusM
                val bob = if (t.kind == TargetKind.BALLOON) sin(t.phaseRad * 3f) * 14f else sin(t.phaseRad * 2f) * 32f
                t.y = t.baseAltM + bob
            }

            // Blocaje frontal suave para misil guiado
            val dx = t.x - state.position.x
            val dy = t.y - state.position.y
            val dz = t.z - state.position.z
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            if (dist in 35f..3600f) {
                val invD = 1f / dist
                val dot = dx * invD * tmpForward.x + dy * invD * tmpForward.y + dz * invD * tmpForward.z
                if (dot > 0.72f && dot > bestScore) {
                    bestScore = dot
                    bestLockId = t.id
                }
            }
        }
        lockedTargetId = bestLockId

        // 2. Disparo automático de cañón (munición infinita)
        if (cannonHeld && cannonCooldownSec <= 0f) {
            fireCannon(state)
            cannonCooldownSec = 0.085f
            pendingCannonEvent = true
        }

        // 3. Actualizar trazadoras y colisiones
        for (i in tracers.indices) {
            val b = tracers[i]
            if (!b.active) continue
            b.lifeSec -= dt
            if (b.lifeSec <= 0f) {
                b.active = false
                continue
            }
            b.x += b.vx * dt
            b.y += b.vy * dt
            b.z += b.vz * dt
            if (checkImpact(b.x, b.y, b.z, 18f)) {
                b.active = false
            }
        }

        // 4. Actualizar misiles guiados ligeros
        for (i in missiles.indices) {
            val m = missiles[i]
            if (!m.active) continue
            m.lifeSec -= dt
            if (m.lifeSec <= 0f) {
                m.active = false
                continue
            }
            val tgt = targets.firstOrNull { it.id == m.targetId && it.active }
            if (tgt != null) {
                val dx = tgt.x - m.x
                val dy = tgt.y - m.y
                val dz = tgt.z - m.z
                val d = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1f)
                val desiredSpeed = 520f
                val tvx = dx / d * desiredSpeed
                val tvy = dy / d * desiredSpeed
                val tvz = dz / d * desiredSpeed
                val steer = (dt * 4.8f).coerceAtMost(1f)
                m.vx += (tvx - m.vx) * steer
                m.vy += (tvy - m.vy) * steer
                m.vz += (tvz - m.vz) * steer
            }
            m.x += m.vx * dt
            m.y += m.vy * dt
            m.z += m.vz * dt
            if (checkImpact(m.x, m.y, m.z, 34f)) {
                m.active = false
            }
        }

        // Nueva oleada si se limpiaron todos los blancos
        if (activeCount == 0) {
            wave++
            pendingPointsAward += 120
            spawnWave(state.position.x, state.position.z + 1100f, WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z).coerceAtLeast(18f))
        }
    }

    private fun fireCannon(state: FlightState) {
        val bolt = tracers[tracerCursor]
        tracerCursor = (tracerCursor + 1) % tracers.size
        state.orientation.rotateToWorld(0f, 0f, -1f, tmpForward)
        val speed = 640f + state.airspeedMs
        bolt.x = state.position.x + tmpForward.x * 9f
        bolt.y = state.position.y + tmpForward.y * 9f - 0.8f
        bolt.z = state.position.z + tmpForward.z * 9f
        bolt.vx = tmpForward.x * speed + state.velocity.x * 0.25f
        bolt.vy = tmpForward.y * speed + state.velocity.y * 0.25f
        bolt.vz = tmpForward.z * speed + state.velocity.z * 0.25f
        bolt.lifeSec = 2.6f
        bolt.active = true
    }

    fun tryFireMissile(state: FlightState): Boolean {
        if (!active || missileCooldownSec > 0f) return false
        val m = missiles[missileCursor]
        missileCursor = (missileCursor + 1) % missiles.size
        state.orientation.rotateToWorld(0f, 0f, -1f, tmpForward)
        val launchSpeed = 280f + state.airspeedMs
        m.x = state.position.x + tmpForward.x * 10f
        m.y = state.position.y + tmpForward.y * 10f - 1.2f
        m.z = state.position.z + tmpForward.z * 10f
        m.vx = tmpForward.x * launchSpeed
        m.vy = tmpForward.y * launchSpeed
        m.vz = tmpForward.z * launchSpeed
        m.targetId = lockedTargetId
        m.lifeSec = 8.0f
        m.active = true
        missileCooldownSec = missileReloadDurationSec
        pendingMissileEvent = true
        return true
    }

    private fun checkImpact(px: Float, py: Float, pz: Float, extraRadius: Float): Boolean {
        for (i in targets.indices) {
            val t = targets[i]
            if (!t.active) continue
            val dx = t.x - px
            val dy = t.y - py
            val dz = t.z - pz
            val r = t.kind.hitRadiusM + extraRadius
            if (dx * dx + dy * dy + dz * dz <= r * r) {
                t.active = false
                t.respawnTimerSec = 14f
                kills++
                score += t.kind.points
                pendingPointsAward += (t.kind.points / 2)
                pendingHitEvent = true
                lastHitLabel = "${t.kind.label} abatido (+${t.kind.points / 2} pts)"
                return true
            }
        }
        return false
    }
}
