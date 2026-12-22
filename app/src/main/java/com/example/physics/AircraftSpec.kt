package com.example.physics

import kotlin.math.PI
import kotlin.math.abs

enum class AircraftType(
    val id: String,
    val displayName: String,
    val shortName: String,
    val isAmphibious: Boolean = false,
    val isCombatCapable: Boolean = false
) {
    CESSNA("cessna", "Avioneta clásica 172", "Avioneta"),
    SEAPLANE("seaplane", "Hidroavión anfibio C-206", "Hidroavión", isAmphibious = true),
    TURBOPROP("turboprop", "Turbohélice AT-42", "Turbohélice"),
    JET("jet", "Jet privado CJ-400", "Jet privado"),
    FIGHTER("fighter", "Caza interceptor VX-29", "Interceptor", isCombatCapable = true),
    STEALTH("stealth", "Caza furtivo SF-57", "Furtivo", isCombatCapable = true)
}

/**
 * Niveles de mejora persistentes [1..5] por aeronave en 4 categorías simples.
 */
data class AircraftUpgrades(
    val engine: Int = 1,
    val agility: Int = 1,
    val fuel: Int = 1,
    val stability: Int = 1
) {
    fun levelOf(category: UpgradeCategory): Int = when (category) {
        UpgradeCategory.ENGINE -> engine
        UpgradeCategory.AGILITY -> agility
        UpgradeCategory.FUEL -> fuel
        UpgradeCategory.STABILITY -> stability
    }

    fun upgraded(category: UpgradeCategory): AircraftUpgrades = when (category) {
        UpgradeCategory.ENGINE -> copy(engine = (engine + 1).coerceAtMost(MAX_LEVEL))
        UpgradeCategory.AGILITY -> copy(agility = (agility + 1).coerceAtMost(MAX_LEVEL))
        UpgradeCategory.FUEL -> copy(fuel = (fuel + 1).coerceAtMost(MAX_LEVEL))
        UpgradeCategory.STABILITY -> copy(stability = (stability + 1).coerceAtMost(MAX_LEVEL))
    }

    fun thrustMultiplier(): Float = 1f + (engine - 1) * 0.08f
    fun speedLimitMultiplier(): Float = 1f + (engine - 1) * 0.06f
    fun agilityMultiplier(): Float = 1f + (agility - 1) * 0.09f
    fun fuelCapacityMultiplier(): Float = 1f + (fuel - 1) * 0.14f
    fun fuelBurnMultiplier(): Float = (1f - (fuel - 1) * 0.08f).coerceAtLeast(0.62f)
    fun stabilityMultiplier(): Float = 1f + (stability - 1) * 0.10f
    fun brakeMultiplier(): Float = 1f + (stability - 1) * 0.11f

    companion object {
        const val MAX_LEVEL = 5

        fun upgradeCost(currentLevel: Int): Int? = when (currentLevel) {
            1 -> 120
            2 -> 220
            3 -> 360
            4 -> 540
            else -> null
        }
    }
}

enum class UpgradeCategory(val displayName: String, val subtitle: String) {
    ENGINE("Velocidad / Motor", "Empuje y crucero"),
    AGILITY("Agilidad / Manejo", "Respuesta de giro"),
    FUEL("Autonomía / Comb.", "Tanque y eficiencia"),
    STABILITY("Estabilidad / Frenos", "Amortiguación y parada")
}

/**
 * Configuración aerodinámica, estructural y motriz independiente por aeronave.
 */
data class AircraftSpec(
    val type: AircraftType,
    val emptyMassKg: Float,
    val fuelCapacityKg: Float,
    val wingAreaM2: Float,
    val wingSpanM: Float,
    val maxThrustN: Float,
    val afterburnerMultiplier: Float,
    val maxRpm: Float,
    val fuelBurnRateKgPerNs: Float,
    val clZero: Float,
    val clSlopePerRad: Float,
    val clMax: Float,
    val stallAngleDeg: Float,
    val cdZero: Float,
    val inducedDragFactor: Float,
    val flapClBonus: Float,
    val flapCdPenalty: Float,
    val stallSpeedMs: Float,
    val cruiseSpeedMs: Float,
    val vneMs: Float,
    val positiveGLimit: Float,
    val negativeGLimit: Float,
    val rollRateRad: Float,
    val pitchRateRad: Float,
    val yawRateRad: Float,
    val gearHeightM: Float,
    val wheelBaseM: Float,
    val gearSpringK: Float,
    val gearDampingC: Float,
    val maxBrakeDecel: Float,
    val cockpitOffsetX: Float,
    val cockpitOffsetY: Float,
    val cockpitOffsetZ: Float,
    val wingtipSpanHalfM: Float,
    val description: String
) {
    val isAmphibious: Boolean get() = type.isAmphibious
    val isCombatCapable: Boolean get() = type.isCombatCapable

    /** Curva CL en función del ángulo de ataque (rad) y posición de flaps [0..1]. */
    fun computeCl(aoaRad: Float, flaps: Float): Float {
        val stallRad = Math.toRadians((stallAngleDeg + flaps * 2.5f).toDouble()).toFloat()
        val absAoa = abs(aoaRad)
        val sign = if (aoaRad >= 0f) 1f else -1f
        val effectiveClZero = clZero + flaps * flapClBonus

        return if (absAoa <= stallRad) {
            (effectiveClZero + clSlopePerRad * aoaRad).coerceIn(-clMax * 0.85f, clMax + flaps * flapClBonus)
        } else {
            val excess = ((absAoa - stallRad) / (PI.toFloat() * 0.35f)).coerceIn(0f, 1f)
            val peak = effectiveClZero + clSlopePerRad * stallRad * sign
            val postStall = sign * (0.9f * kotlin.math.sin(2.0 * absAoa).toFloat())
            peak * (1f - excess) + postStall * excess
        }
    }

    /** Curva CD polar parabólica + resistencia parásita por flaps, tren y post-pérdida. */
    fun computeCd(cl: Float, aoaRad: Float, flaps: Float, gearDown: Float): Float {
        val absAoa = abs(aoaRad)
        val stallRad = Math.toRadians(stallAngleDeg.toDouble()).toFloat()
        val stallDrag = if (absAoa > stallRad) {
            val k = ((absAoa - stallRad) * 1.4f).coerceIn(0f, 1.8f)
            k * k * 0.65f
        } else 0f
        return cdZero + inducedDragFactor * cl * cl + flaps * flapCdPenalty + gearDown * 0.022f + stallDrag
    }
}

object AircraftCatalog {
    val cessna = AircraftSpec(
        type = AircraftType.CESSNA,
        emptyMassKg = 767f,
        fuelCapacityKg = 165f,
        wingAreaM2 = 16.2f,
        wingSpanM = 11.0f,
        maxThrustN = 3400f,
        afterburnerMultiplier = 1.0f,
        maxRpm = 2700f,
        fuelBurnRateKgPerNs = 0.000016f,
        clZero = 0.32f,
        clSlopePerRad = 5.0f,
        clMax = 1.62f,
        stallAngleDeg = 16.5f,
        cdZero = 0.028f,
        inducedDragFactor = 0.055f,
        flapClBonus = 0.48f,
        flapCdPenalty = 0.040f,
        stallSpeedMs = 22f,
        cruiseSpeedMs = 62f,
        vneMs = 88f,
        positiveGLimit = 3.8f,
        negativeGLimit = -1.52f,
        rollRateRad = 1.45f,
        pitchRateRad = 1.05f,
        yawRateRad = 0.85f,
        gearHeightM = 1.55f,
        wheelBaseM = 2.6f,
        gearSpringK = 36000f,
        gearDampingC = 7600f,
        maxBrakeDecel = 7.8f,
        cockpitOffsetX = 0f,
        cockpitOffsetY = 0.62f,
        cockpitOffsetZ = -0.35f,
        wingtipSpanHalfM = 5.5f,
        description = "Súper dócil y fácil de volar, ideal para despegar y explorar sin prisas."
    )

    val seaplane = AircraftSpec(
        type = AircraftType.SEAPLANE,
        emptyMassKg = 1180f,
        fuelCapacityKg = 280f,
        wingAreaM2 = 18.8f,
        wingSpanM = 12.6f,
        maxThrustN = 5200f,
        afterburnerMultiplier = 1.0f,
        maxRpm = 2650f,
        fuelBurnRateKgPerNs = 0.000015f,
        clZero = 0.34f,
        clSlopePerRad = 5.1f,
        clMax = 1.68f,
        stallAngleDeg = 16.5f,
        cdZero = 0.036f,
        inducedDragFactor = 0.054f,
        flapClBonus = 0.50f,
        flapCdPenalty = 0.042f,
        stallSpeedMs = 24f,
        cruiseSpeedMs = 74f,
        vneMs = 104f,
        positiveGLimit = 3.6f,
        negativeGLimit = -1.4f,
        rollRateRad = 1.32f,
        pitchRateRad = 1.02f,
        yawRateRad = 0.88f,
        gearHeightM = 2.05f,
        wheelBaseM = 3.2f,
        gearSpringK = 52000f,
        gearDampingC = 11200f,
        maxBrakeDecel = 7.5f,
        cockpitOffsetX = 0f,
        cockpitOffsetY = 0.96f,
        cockpitOffsetZ = -0.45f,
        wingtipSpanHalfM = 6.3f,
        description = "Anfibio con flotadores: despega y ameriza en mar o lagos."
    )

    val turboprop = AircraftSpec(
        type = AircraftType.TURBOPROP,
        emptyMassKg = 5400f,
        fuelCapacityKg = 2400f,
        wingAreaM2 = 34.0f,
        wingSpanM = 19.6f,
        maxThrustN = 23500f,
        afterburnerMultiplier = 1.0f,
        maxRpm = 100f,
        fuelBurnRateKgPerNs = 0.000013f,
        clZero = 0.28f,
        clSlopePerRad = 5.0f,
        clMax = 1.60f,
        stallAngleDeg = 15.5f,
        cdZero = 0.025f,
        inducedDragFactor = 0.046f,
        flapClBonus = 0.54f,
        flapCdPenalty = 0.046f,
        stallSpeedMs = 36f,
        cruiseSpeedMs = 128f,
        vneMs = 175f,
        positiveGLimit = 3.5f,
        negativeGLimit = -1.4f,
        rollRateRad = 1.18f,
        pitchRateRad = 0.92f,
        yawRateRad = 0.78f,
        gearHeightM = 2.25f,
        wheelBaseM = 6.4f,
        gearSpringK = 225000f,
        gearDampingC = 39000f,
        maxBrakeDecel = 8.9f,
        cockpitOffsetX = 0f,
        cockpitOffsetY = 1.05f,
        cockpitOffsetZ = -3.8f,
        wingtipSpanHalfM = 9.8f,
        description = "Bimotor estable de gran autonomía para travesías entre aeródromos."
    )

    val jet = AircraftSpec(
        type = AircraftType.JET,
        emptyMassKg = 4400f,
        fuelCapacityKg = 2100f,
        wingAreaM2 = 24.5f,
        wingSpanM = 15.6f,
        maxThrustN = 29500f,
        afterburnerMultiplier = 1.0f,
        maxRpm = 100f,
        fuelBurnRateKgPerNs = 0.000015f,
        clZero = 0.22f,
        clSlopePerRad = 4.9f,
        clMax = 1.48f,
        stallAngleDeg = 15.0f,
        cdZero = 0.021f,
        inducedDragFactor = 0.048f,
        flapClBonus = 0.52f,
        flapCdPenalty = 0.048f,
        stallSpeedMs = 44f,
        cruiseSpeedMs = 165f,
        vneMs = 225f,
        positiveGLimit = 4.2f,
        negativeGLimit = -1.7f,
        rollRateRad = 1.65f,
        pitchRateRad = 1.02f,
        yawRateRad = 0.72f,
        gearHeightM = 1.95f,
        wheelBaseM = 5.2f,
        gearSpringK = 195000f,
        gearDampingC = 34000f,
        maxBrakeDecel = 9.5f,
        cockpitOffsetX = 0f,
        cockpitOffsetY = 0.78f,
        cockpitOffsetZ = -2.35f,
        wingtipSpanHalfM = 7.8f,
        description = "Jet ejecutivo rápido, silencioso y cómodo para vuelos de largo alcance."
    )

    val fighter = AircraftSpec(
        type = AircraftType.FIGHTER,
        emptyMassKg = 9400f,
        fuelCapacityKg = 3400f,
        wingAreaM2 = 28.0f,
        wingSpanM = 10.6f,
        maxThrustN = 90000f,
        afterburnerMultiplier = 1.55f,
        maxRpm = 105f,
        fuelBurnRateKgPerNs = 0.000021f,
        clZero = 0.08f,
        clSlopePerRad = 4.4f,
        clMax = 1.65f,
        stallAngleDeg = 22.0f,
        cdZero = 0.017f,
        inducedDragFactor = 0.044f,
        flapClBonus = 0.36f,
        flapCdPenalty = 0.036f,
        stallSpeedMs = 54f,
        cruiseSpeedMs = 250f,
        vneMs = 460f,
        positiveGLimit = 9.0f,
        negativeGLimit = -3.0f,
        rollRateRad = 3.2f,
        pitchRateRad = 2.0f,
        yawRateRad = 1.1f,
        gearHeightM = 1.95f,
        wheelBaseM = 5.4f,
        gearSpringK = 360000f,
        gearDampingC = 58000f,
        maxBrakeDecel = 11.8f,
        cockpitOffsetX = 0f,
        cockpitOffsetY = 0.92f,
        cockpitOffsetZ = -2.85f,
        wingtipSpanHalfM = 5.3f,
        description = "Caza interceptor ágil con postcombustión y equipo para modo Combate."
    )

    val stealth = AircraftSpec(
        type = AircraftType.STEALTH,
        emptyMassKg = 11200f,
        fuelCapacityKg = 4200f,
        wingAreaM2 = 34.0f,
        wingSpanM = 12.2f,
        maxThrustN = 128000f,
        afterburnerMultiplier = 1.65f,
        maxRpm = 108f,
        fuelBurnRateKgPerNs = 0.000020f,
        clZero = 0.10f,
        clSlopePerRad = 4.6f,
        clMax = 1.75f,
        stallAngleDeg = 26.0f,
        cdZero = 0.014f,
        inducedDragFactor = 0.038f,
        flapClBonus = 0.34f,
        flapCdPenalty = 0.032f,
        stallSpeedMs = 50f,
        cruiseSpeedMs = 290f,
        vneMs = 540f,
        positiveGLimit = 9.5f,
        negativeGLimit = -3.2f,
        rollRateRad = 3.65f,
        pitchRateRad = 2.35f,
        yawRateRad = 1.35f,
        gearHeightM = 2.05f,
        wheelBaseM = 6.0f,
        gearSpringK = 420000f,
        gearDampingC = 68000f,
        maxBrakeDecel = 12.8f,
        cockpitOffsetX = 0f,
        cockpitOffsetY = 0.96f,
        cockpitOffsetZ = -3.45f,
        wingtipSpanHalfM = 6.1f,
        description = "Caza furtivo de 5.ª generación: máxima velocidad, empuje y maniobrabilidad."
    )

    val all: List<AircraftSpec> = listOf(cessna, seaplane, turboprop, jet, fighter, stealth)

    fun byType(type: AircraftType): AircraftSpec = when (type) {
        AircraftType.CESSNA -> cessna
        AircraftType.SEAPLANE -> seaplane
        AircraftType.TURBOPROP -> turboprop
        AircraftType.JET -> jet
        AircraftType.FIGHTER -> fighter
        AircraftType.STEALTH -> stealth
    }
}
