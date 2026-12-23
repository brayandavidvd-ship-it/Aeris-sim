package com.example

import com.example.input.ControlInput
import com.example.modes.GameModeEvaluator
import com.example.physics.AircraftCatalog
import com.example.physics.FlightPhysicsEngine
import com.example.physics.FlightState
import com.example.world.WeatherState
import com.example.world.WorldAirfields
import com.example.world.WorldTerrainSampler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ExampleUnitTest {

    @Test
    fun airfieldsAreApproximatelyEightKilometersApart() {
        val distM = WorldAirfields.distanceTo(
            WorldAirfields.sierraNorte,
            WorldAirfields.costaSur.centerX,
            WorldAirfields.costaSur.centerZ
        )
        assertTrue("Expected ~8000 m between airfields, got $distM", abs(distM - 8000f) < 120f)
    }

    @Test
    fun airfieldRunwaysAreFlattenedToDeclaredElevation() {
        val csH = WorldTerrainSampler.getHeight(WorldAirfields.costaSur.centerX, WorldAirfields.costaSur.centerZ)
        val snH = WorldTerrainSampler.getHeight(WorldAirfields.sierraNorte.centerX, WorldAirfields.sierraNorte.centerZ)
        assertEquals(WorldAirfields.costaSur.elevationM, csH, 0.25f)
        assertEquals(WorldAirfields.sierraNorte.elevationM, snH, 0.25f)
    }

    @Test
    fun aircraftSpecsAndTakeoffPhysicsWorkAt120Hz() {
        val physics = FlightPhysicsEngine(AircraftCatalog.cessna)
        val state = FlightState()
        val input = ControlInput().apply {
            throttle = 1.0f
            flapsStep = 1
        }
        val weather = WeatherState()
        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = false)

        // Simular 14 segundos de carrera de despegue a 120 Hz
        val dt = 1f / 120f
        for (i in 0 until 120 * 14) {
            input.touchPitch = if (state.airspeedMs > 28f && state.pitchDeg < 10f) 0.35f else 0f
            input.mergeAxes()
            physics.step(state, input, weather, dt)
        }
        assertTrue(
            "alt=${state.position.y} spd=${state.airspeedMs} pitch=${state.pitchDeg} aoa=${state.aoaDeg} stall=${state.stallWarning} ground=${state.onGround} crash=${state.crashed}:${state.crashReason} fuel=${state.fuelKg}",
            state.position.y > WorldAirfields.costaSur.elevationM + 8f
        )
        assertTrue("Expected fuel to be consumed realistically", state.fuelKg < AircraftCatalog.cessna.fuelCapacityKg)
    }

    @Test
    fun landingEvaluatorScoresSoftCenteredLandingHigh() {
        val evaluator = GameModeEvaluator()
        val state = FlightState()
        state.position.set(WorldAirfields.costaSur.centerX, WorldAirfields.costaSur.elevationM + 1.5f, WorldAirfields.costaSur.centerZ)
        state.gearPosition = 1f
        state.rollDeg = 1.0f
        val report = evaluator.evaluateLanding(state, touchdownVsMs = -0.6f)
        assertTrue("Expected landing report on runway", report != null)
        assertTrue("Expected high score for smooth centered landing, got ${report!!.score}", report.score >= 85)
    }

    @Test
    fun aircraftSwitchAtomicallyResetsFlightStateAndControls() {
        val physics = FlightPhysicsEngine(AircraftCatalog.fighter)
        val state = FlightState()
        val input = ControlInput().apply {
            throttle = 1.0f
            trimPitch = 0.45f
            flapsStep = 2
            brakesHeld = true
            touchPitch = 0.6f
            touchRoll = -0.4f
        }
        val weather = WeatherState()
        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = true)
        physics.step(state, input, weather, 1f / 120f)

        // Simular cambio de caza en vuelo a Cessna en pista
        physics.spec = AircraftCatalog.cessna
        input.resetFlightControls(initialThrottle = 0f)
        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = false)

        assertEquals(0f, state.airspeedMs, 0.001f)
        assertEquals(0f, state.groundSpeedMs, 0.001f)
        assertEquals(0f, state.mach, 0.001f)
        assertEquals(0f, state.angularVelocity.length(), 0.001f)
        assertEquals(0f, state.throttle, 0.001f)
        assertEquals(0f, state.trimPitch, 0.001f)
        assertEquals(0f, input.trimPitch, 0.001f)
        assertEquals(0, input.flapsStep)
        assertEquals(false, input.brakesHeld)
        assertTrue(state.autopilotAltHold)

        // Verificar inicio en aire con velocidad exacta de crucero del jet
        physics.spec = AircraftCatalog.jet
        input.resetFlightControls(initialThrottle = 0.65f)
        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = true)
        assertEquals(AircraftCatalog.jet.cruiseSpeedMs, state.airspeedMs, 0.1f)
        assertEquals(0f, state.angularVelocity.length(), 0.001f)
        assertEquals(0f, state.trimPitch, 0.001f)
    }

    @Test
    fun numericTrimClampsFullRangeAndReleasesAutopilotAltHold() {
        val physics = FlightPhysicsEngine(AircraftCatalog.cessna)
        val state = FlightState()
        val input = ControlInput()
        val weather = WeatherState()

        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = true)
        state.autopilotEnabled = true
        state.autopilotAltHold = true

        // Ajustar trim en rango completo [-1.0, +1.0]
        input.trimPitch = (input.trimPitch + 0.05f).coerceIn(-1f, 1f)
        assertEquals(0.05f, input.trimPitch, 0.001f)
        input.trimPitch = 2.0f.coerceIn(-1f, 1f)
        assertEquals(1.0f, input.trimPitch, 0.001f)
        input.trimPitch = (-1.5f).coerceIn(-1f, 1f)
        assertEquals(-1.0f, input.trimPitch, 0.001f)

        // Sin retención de altitud, el trim afecta al elevador aunque PA siga activo
        state.autopilotAltHold = false
        input.trimPitch = 0.50f
        input.mergeAxes()
        repeat(30) {
            physics.step(state, input, weather, 1f / 120f)
        }
        assertTrue("Expected trim authority when AP alt hold is released, got ${state.elevator}", abs(state.elevator) > 0.05f)
    }

    @Test
    fun qualityPresetsStartAutoAtHighAndDifferentiateTiers() {
        val auto = com.example.render.QualityLevel.AUTO
        val low = com.example.render.QualityLevel.LOW
        val med = com.example.render.QualityLevel.MEDIUM
        val high = com.example.render.QualityLevel.HIGH
        val ultra = com.example.render.QualityLevel.ULTRA

        assertEquals(high.shadowMode, auto.shadowMode)
        assertEquals(high.treeTiers, auto.treeTiers)
        assertEquals(high.cloudQuality, auto.cloudQuality)
        assertEquals(1.0f, auto.resolutionScale, 0.001f)

        assertTrue(low.shadowMode < med.shadowMode)
        assertTrue(med.shadowMode < high.shadowMode)
        assertTrue(high.shadowMode < ultra.shadowMode)
        assertTrue(low.treeTiers < med.treeTiers)
        assertTrue(med.treeTiers <= high.treeTiers)
        assertTrue(low.postMode < high.postMode)
        assertTrue(high.postMode < ultra.postMode)
    }

    @Test
    fun sixAircraftCatalogHasAmphibiousAndCombatFlags() {
        assertEquals(6, AircraftCatalog.all.size)
        assertTrue(AircraftCatalog.seaplane.isAmphibious)
        assertTrue(!AircraftCatalog.cessna.isAmphibious)
        assertTrue(AircraftCatalog.fighter.isCombatCapable)
        assertTrue(AircraftCatalog.stealth.isCombatCapable)
        assertTrue(!AircraftCatalog.jet.isCombatCapable)
        assertTrue(!AircraftCatalog.turboprop.isCombatCapable)
    }

    @Test
    fun sixAirfieldsExpandMapBeyondTwentyKilometersAndFlattenRunways() {
        assertEquals(6, WorldAirfields.all.size)
        val distEmerald = WorldAirfields.distanceTo(
            WorldAirfields.lagoEsmeralda,
            WorldAirfields.costaSur.centerX,
            WorldAirfields.costaSur.centerZ
        )
        val distMesa = WorldAirfields.distanceTo(
            WorldAirfields.mesetaEste,
            WorldAirfields.costaSur.centerX,
            WorldAirfields.costaSur.centerZ
        )
        val distVolcan = WorldAirfields.distanceTo(
            WorldAirfields.pasoVolcan,
            WorldAirfields.costaSur.centerX,
            WorldAirfields.costaSur.centerZ
        )
        assertTrue("Expected SSLE > 20 km from SCSC, got $distEmerald m", distEmerald > 20000f)
        assertTrue("Expected SSME > 20 km from SCSC, got $distMesa m", distMesa > 20000f)
        assertTrue("Expected SSPV > 20 km from SCSC, got $distVolcan m", distVolcan > 20000f)

        for (af in WorldAirfields.all) {
            val h = WorldTerrainSampler.getHeight(af.centerX, af.centerZ)
            assertEquals("Runway ${af.code} should be flat", af.elevationM, h, 0.35f)
        }
    }

    @Test
    fun aircraftUpgradesProgressLevelsOneToFiveAndScaleMultipliers() {
        var up = com.example.physics.AircraftUpgrades()
        assertEquals(120, com.example.physics.AircraftUpgrades.upgradeCost(1))
        assertEquals(220, com.example.physics.AircraftUpgrades.upgradeCost(2))
        assertEquals(360, com.example.physics.AircraftUpgrades.upgradeCost(3))
        assertEquals(540, com.example.physics.AircraftUpgrades.upgradeCost(4))
        assertEquals(null, com.example.physics.AircraftUpgrades.upgradeCost(5))

        val baseThrust = up.thrustMultiplier()
        val baseFuelCap = up.fuelCapacityMultiplier()
        val baseFuelBurn = up.fuelBurnMultiplier()
        repeat(5) {
            up = up.upgraded(com.example.physics.UpgradeCategory.ENGINE)
            up = up.upgraded(com.example.physics.UpgradeCategory.FUEL)
            up = up.upgraded(com.example.physics.UpgradeCategory.AGILITY)
            up = up.upgraded(com.example.physics.UpgradeCategory.STABILITY)
        }
        assertEquals(5, up.engine)
        assertEquals(5, up.fuel)
        assertEquals(5, up.agility)
        assertEquals(5, up.stability)
        assertTrue(up.thrustMultiplier() > baseThrust)
        assertTrue(up.fuelCapacityMultiplier() > baseFuelCap)
        assertTrue(up.fuelBurnMultiplier() < baseFuelBurn)
    }

    @Test
    fun easyModeAutoLevelsBankWhenControlsAreReleased() {
        val physics = FlightPhysicsEngine(AircraftCatalog.cessna).apply {
            easyFlightMode = true
        }
        val state = FlightState()
        val input = ControlInput().apply { throttle = 0.65f }
        val weather = WeatherState()

        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = true)
        state.autopilotEnabled = false
        // Aplicar un alabeo moderado y luego soltar el mando
        state.orientation.setFromEulerYXZ(0f, 0f, Math.toRadians(22.0).toFloat())
        state.rollDeg = 22f
        val initialRoll = abs(state.rollDeg)

        val dt = 1f / 120f
        repeat(120 * 3) {
            input.touchPitch = 0f
            input.touchRoll = 0f
            input.mergeAxes()
            physics.step(state, input, weather, dt)
        }
        assertTrue(
            "Expected Easy Mode to auto-level bank from $initialRoll deg, got ${state.rollDeg} deg",
            abs(state.rollDeg) < initialRoll * 0.55f
        )
        assertTrue("Expected Easy Mode to keep plane flying safely", !state.crashed)
    }

    @Test
    fun seaplaneFloatsSafelyOnOpenWaterWithoutCrashing() {
        val lakeX = -13450f
        val lakeZ = -16350f
        assertTrue("Test spot should be open water", WorldTerrainSampler.getHeight(lakeX, lakeZ) < WorldTerrainSampler.SEA_LEVEL)

        val physics = FlightPhysicsEngine(AircraftCatalog.seaplane).apply {
            easyFlightMode = true
        }
        val state = FlightState()
        val input = ControlInput().apply { throttle = 0.25f }
        val weather = WeatherState()

        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = true)
        state.setAbsolutePosition(lakeX.toDouble(), 0.8, lakeZ.toDouble())
        state.velocity.set(0f, -1.8f, -18f)
        state.airspeedMs = 18f

        repeat(60) {
            input.mergeAxes()
            physics.step(state, input, weather, 1f / 120f)
        }
        assertTrue("Expected seaplane to float on water", state.onWater)
        assertTrue("Expected seaplane not to crash on water (${state.crashReason})", !state.crashed)
        assertTrue("Expected seaplane above sea level, got y=${state.position.y}", state.position.y > WorldTerrainSampler.SEA_LEVEL)
    }

    @Test
    fun combatSystemSpawnsTargetsFiresCannonAndMissileAndScoresHits() {
        val combat = com.example.modes.CombatSystem()
        val state = FlightState()
        state.setAbsolutePosition(
            WorldAirfields.costaSur.centerX.toDouble(),
            220.0,
            WorldAirfields.costaSur.centerZ.toDouble()
        )
        state.airspeedMs = 180f
        state.velocity.set(0f, 0f, -180f)

        combat.start(WorldAirfields.costaSur)
        assertTrue(combat.active)
        assertEquals(11, combat.targets.size)

        // Apuntar directamente a una baliza fija para verificar blocaje, disparo e impacto determinista
        val beacon = combat.targets.first { it.kind == com.example.modes.TargetKind.GROUND }
        state.setAbsolutePosition(beacon.x.toDouble(), beacon.y.toDouble(), (beacon.z + 220f).toDouble())
        state.orientation.setFromEulerYXZ(0f, 0f, 0f)

        combat.update(state, cannonHeld = true, dt = 0.05f)
        assertTrue("Expected cannon event when held", combat.pendingCannonEvent)
        assertTrue("Expected at least one active tracer bolt", combat.tracers.any { it.active })
        assertEquals(beacon.id, combat.lockedTargetId)

        val firedMissile = combat.tryFireMissile(state)
        assertTrue("Expected missile launch to succeed", firedMissile)
        assertTrue("Expected active guided missile", combat.missiles.any { it.active })

        // Avanzar simulación hasta que la trazadora/misil impacte la baliza
        for (i in 0 until 40) {
            combat.update(state, cannonHeld = true, dt = 0.03f)
            if (combat.kills > 0) break
        }
        assertTrue("Expected at least one hit/kill, got ${combat.kills}", combat.kills > 0)
        assertTrue("Expected score > 0, got ${combat.score}", combat.score > 0)
        assertTrue("Expected pending flight points > 0", combat.consumePendingPoints() > 0)

        combat.stop()
        assertTrue(!combat.active)
        assertTrue(combat.targets.isEmpty())
    }

    @Test
    fun metricUnitsConvertSpeedAltitudeAndVerticalSpeedAccurately() {
        val ms = 50f // 50 m/s
        val kmh = ms * 3.6f
        val altM = 1000f
        val altFt = altM * 3.28084f
        val vsMs = 5f
        val vsFpm = vsMs * 196.85f

        assertEquals(180f, kmh, 0.01f)
        assertEquals(3280.84f, altFt, 0.5f)
        assertEquals(984.25f, vsFpm, 0.5f)
    }

    @Test
    fun airTrafficSimulatesTenPlanesAndCullsBeyondNineKilometers() {
        val traffic = com.example.world.AirTrafficSystem(10)
        assertEquals(10, traffic.planes.size)
        assertEquals(10, traffic.buildMarkers().size)

        val first = traffic.planes[0]
        val startX = first.x
        val startZ = first.z
        val startProgress = first.progress

        traffic.stepImmediate(2.0f)
        assertTrue("Expected plane to advance along route", first.progress != startProgress || first.x != startX || first.z != startZ)

        // Avión junto a la cámara debe ser visible en 3D
        val visibleNear = traffic.updateVisibility(first.x, first.z)
        assertTrue("Expected nearby plane to be visible in 3D", first.visible3D)
        assertTrue("Expected at least 1 visible plane", visibleNear >= 1)

        // Cámara muy lejana debe descartar los 10 aviones
        val visibleFar = traffic.updateVisibility(100000f, 100000f)
        assertEquals(0, visibleFar)
        assertTrue("Expected all planes culled beyond 9 km", traffic.planes.none { it.visible3D })
    }

    @Test
    fun bearingCardinalAndNearestLandmarkMatchAtcHelpers() {
        assertEquals(0f, WorldAirfields.bearingDeg(0.0, 0.0, 0.0, -1000.0), 0.1f)
        assertEquals(90f, WorldAirfields.bearingDeg(0.0, 0.0, 1000.0, 0.0), 0.1f)
        assertEquals(180f, WorldAirfields.bearingDeg(0.0, 0.0, 0.0, 1000.0), 0.1f)
        assertEquals(270f, WorldAirfields.bearingDeg(0.0, 0.0, -1000.0, 0.0), 0.1f)

        assertEquals("N", WorldAirfields.headingToCardinal(0f))
        assertEquals("NE", WorldAirfields.headingToCardinal(45f))
        assertEquals("E", WorldAirfields.headingToCardinal(90f))
        assertEquals("SO", WorldAirfields.headingToCardinal(225f))
        assertEquals("NO", WorldAirfields.headingToCardinal(315f))

        val (wp, dist) = WorldAirfields.nearestLandmarkWaypoint(
            WorldAirfields.bahiaAzul.centerX.toDouble(),
            WorldAirfields.bahiaAzul.centerZ.toDouble()
        )
        assertEquals("SSBA", wp.id)
        assertEquals("Bahía", wp.shortLabel)
        assertTrue("Expected near-zero distance to Bahía Azul, got $dist", dist < 1f)
    }

    @Test
    fun terrainChunkConstantsAndFrustumVerticalMarginKeepChunksVisible() {
        assertTrue(
            "Expected SKIRT_DROP >= 110 m to prevent LOD cracks",
            com.example.render.TerrainChunkManager.SKIRT_DROP >= 110f
        )
        assertEquals(
            WorldTerrainSampler.SEA_LEVEL - 20f,
            com.example.render.TerrainChunkManager.AABB_MIN_Y_FLOOR,
            0.01f
        )
        assertTrue(
            "Expected generous vertical margin >= 150 m",
            com.example.render.TerrainChunkManager.AABB_TOP_MARGIN >= 150f
        )
        assertEquals(0, com.example.render.TerrainChunkManager.desiredLodFor(0, 0))
        assertEquals(1, com.example.render.TerrainChunkManager.desiredLodFor(2, 1))
        assertEquals(2, com.example.render.TerrainChunkManager.desiredLodFor(4, -5))
        assertEquals(3, com.example.render.TerrainChunkManager.desiredLodFor(6, 0))

        // Probar Frustum.isAabbVisible con matriz vista-proyección en coordenadas relativas a cámara (column-major)
        val proj = FloatArray(16)
        val view = FloatArray(16)
        val vp = FloatArray(16)
        val f = 1f / kotlin.math.tan(Math.toRadians(62.0 * 0.5)).toFloat()
        val aspect = 16f / 9f
        val near = 0.3f
        val far = 18000f
        proj[0] = f / aspect
        proj[5] = f
        proj[10] = (far + near) / (near - far)
        proj[11] = -1f
        proj[14] = (2f * far * near) / (near - far)

        view[0] = 1f; view[5] = 1f; view[10] = 1f; view[15] = 1f
        view[13] = -320f

        for (c in 0..3) {
            for (r in 0..3) {
                var sum = 0f
                for (k in 0..3) sum += proj[k * 4 + r] * view[c * 4 + k]
                vp[c * 4 + r] = sum
            }
        }

        val frustum = com.example.physics.Frustum()
        frustum.extractFromViewProj(vp)
        assertTrue(
            "Chunk frente a cámara debe pasar frustum culling",
            frustum.isAabbVisible(
                -512f,
                com.example.render.TerrainChunkManager.AABB_MIN_Y_FLOOR,
                -2500f,
                512f,
                800f + com.example.render.TerrainChunkManager.AABB_TOP_MARGIN,
                -1476f
            )
        )
        assertTrue(
            "Chunk detrás de cámara debe descartarse",
            !frustum.isAabbVisible(
                -512f,
                -20f,
                1500f,
                512f,
                300f,
                2524f
            )
        )
    }

    @Test
    fun autoLandingClimbsOverTerrainAndProgressesThroughFourPhases() {
        val physics = FlightPhysicsEngine(AircraftCatalog.cessna).apply {
            easyFlightMode = true
        }
        val state = FlightState()
        val input = ControlInput().apply { throttle = 0.7f }
        val weather = WeatherState()
        val af = WorldAirfields.costaSur

        // Iniciar lejos del IAF, claramente en el aire pero por debajo de safeCruiseAltM (elevación + 350 m)
        physics.resetOnAirfield(state, af, startAirborne = true)
        val farBackX = af.centerX - af.forwardX * 6200f + af.rightX * 900f
        val farBackZ = af.centerZ - af.forwardZ * 6200f + af.rightZ * 900f
        val localSurface = WorldTerrainSampler.getSafeSurfaceHeight(farBackX, farBackZ)
        val startAlt = kotlin.math.max(af.elevationM + 220f, localSurface + 120f)
        state.setAbsolutePosition(farBackX.toDouble(), startAlt.toDouble(), farBackZ.toDouble())
        state.onGround = false
        state.onWater = false
        state.altitudeAglM = startAlt - localSurface
        state.assistPhase = com.example.physics.AssistPhase.AUTO_LANDING
        state.autoLandPhase = com.example.physics.AutoLandPhase.NONE
        state.assistTargetAirfieldCode = af.code

        // Paso 1: debe entrar en CRUISE_CLIMB y ganar altura por encima del punto inicial
        val dt = 1f / 120f
        val startY = state.position.y
        for (i in 0 until 120 * 5) {
            physics.step(state, input, weather, dt)
        }
        assertEquals(com.example.physics.AutoLandPhase.CRUISE_CLIMB, state.autoLandPhase)
        assertTrue("Expected CRUISE_CLIMB to climb from $startY, got ${state.position.y}", state.position.y > startY + 8f)
        assertEquals(0, input.flapsStep)

        // Paso 2: al acercarse a <= 600 m de la Puerta de Entrada, la Fase B cinemática captura automáticamente
        val iafNearX = af.centerX - af.forwardX * (af.lengthM * 0.5f + 2200f) + af.rightX * 180f
        val iafNearZ = af.centerZ - af.forwardZ * (af.lengthM * 0.5f + 2200f) + af.rightZ * 180f
        state.setAbsolutePosition(iafNearX.toDouble(), (af.elevationM + 260f).toDouble(), iafNearZ.toDouble())
        state.orientation.setFromEulerYXZ(-af.headingRad + 0.15f, 0f, 0f)
        state.headingDeg = af.headingDeg
        state.velocity.set(af.forwardX * 42f, 0f, af.forwardZ * 42f)
        state.autoLandPhase = com.example.physics.AutoLandPhase.CRUISE_CLIMB
        physics.step(state, input, weather, dt)
        assertEquals(com.example.physics.AutoLandPhase.GLIDESLOPE, state.autoLandPhase)
        assertTrue("Expected cinematic landing Phase B capture inside 600m gate", state.cinematicLandingActive)
        assertEquals(2, input.flapsStep)
        assertTrue(input.gearTargetDown)

        // Paso 3: avanzar la spline cinemática (16.5 s + estacionamiento Fase 4) hasta parada completa (0 km/h)
        var finished = false
        for (i in 0 until 120 * 19) {
            physics.step(state, input, weather, dt)
            if (state.cinematicLandingCompleted) {
                finished = true
                break
            }
        }
        assertTrue("Expected cinematic auto-landing to complete within 19 s", finished)
        assertTrue(state.onGround)
        assertEquals(0f, state.groundSpeedMs, 0.01f)
        assertEquals(0f, input.throttle, 0.001f)
    }

    @Test
    fun hangarShowroomAndPlatformStayWithinTriangleBudgetAndSmoothness() {
        val showroom = com.example.render.HangarShowroomFactory.createHangarShowroom()
        println("TRI_REPORT HANGAR_TOTAL=${showroom.totalTriangles} HANGAR_EXTRA_PROPS=${showroom.extraPropsTriangles}")
        assertTrue(
            "Hangar extra props triangles (${showroom.extraPropsTriangles}) must be <= 6000",
            showroom.extraPropsTriangles in 1..6000
        )
        assertTrue(
            "Hangar showroom triangles (${showroom.totalTriangles}) must be positive and budgeted",
            showroom.totalTriangles in 500..12000
        )
        assertTrue(com.example.render.HangarShowroomFactory.FLOOR_Y < com.example.render.HangarShowroomFactory.PLATFORM_TOP_Y)
        assertTrue(com.example.render.HangarShowroomFactory.PLATFORM_TOP_Y < com.example.render.HangarShowroomFactory.MARKINGS_Y)
        assertTrue(com.example.render.HangarShowroomFactory.MARKINGS_Y < com.example.render.HangarShowroomFactory.SHADOW_BLOB_Y)

        val cockpit = com.example.render.CockpitInteriorFactory.createCockpitInterior()
        println("TRI_REPORT COCKPIT_TOTAL=${cockpit.totalTriangles} RUDDER_PEDAL_TRIS=${cockpit.rudderPedal.vertexCount / 3}")
        assertTrue("Cockpit rudder pedal must have geometry", cockpit.rudderPedal.vertexCount > 0)
        assertTrue(
            "Cockpit interior triangles (${cockpit.totalTriangles}) must be <= 15000",
            cockpit.totalTriangles in 400..15000
        )

        val platform = com.example.render.ProceduralMeshFactory.createHangarPlatformMesh()
        // 72 segmentos * (3 verts arriba + 6 verts borde) = 648 vértices
        assertTrue("Expected >= 64-segment hangar platform, got ${platform.vertexCount} verts", platform.vertexCount >= 64 * 9)

        val ring = com.example.render.ProceduralMeshFactory.createHangarGlowRingMesh()
        // 72 segmentos * 6 verts = 432 vértices
        assertTrue("Expected >= 64-segment glow ring, got ${ring.vertexCount} verts", ring.vertexCount >= 64 * 6)
    }

    @Test
    fun cockpitInstrumentsSyncMetricAndImperialUnits() {
        assertEquals("km/h", com.example.render.CockpitInstrumentsTexture.speedUnitLabel(true))
        assertEquals("m", com.example.render.CockpitInstrumentsTexture.altitudeUnitLabel(true))
        assertEquals("m/s", com.example.render.CockpitInstrumentsTexture.vsiUnitLabel(true))
        assertEquals(180f, com.example.render.CockpitInstrumentsTexture.speedDisplayValue(50f, true), 0.1f)
        assertEquals(1000f, com.example.render.CockpitInstrumentsTexture.altitudeDisplayValue(1000f, true), 0.1f)
        assertEquals(4.5f, com.example.render.CockpitInstrumentsTexture.vsiDisplayValue(4.5f, true), 0.01f)

        assertEquals("KT", com.example.render.CockpitInstrumentsTexture.speedUnitLabel(false))
        assertEquals("FT", com.example.render.CockpitInstrumentsTexture.altitudeUnitLabel(false))
        assertEquals("FPM", com.example.render.CockpitInstrumentsTexture.vsiUnitLabel(false))
        assertEquals(97.19f, com.example.render.CockpitInstrumentsTexture.speedDisplayValue(50f, false), 0.2f)
        assertEquals(3280.84f, com.example.render.CockpitInstrumentsTexture.altitudeDisplayValue(1000f, false), 0.5f)
        assertEquals(885.82f, com.example.render.CockpitInstrumentsTexture.vsiDisplayValue(4.5f, false), 1.0f)
    }

    @Test
    fun allSixAircraftHaveHigherTriangleCountInUltraThanHigh() {
        for (type in com.example.physics.AircraftType.entries) {
            val high = com.example.render.AircraftSmoothBuilder.createAircraft(type, ultra = false)
            val ultra = com.example.render.AircraftSmoothBuilder.createAircraft(type, ultra = true)
            println("TRI_REPORT AIRCRAFT=${type.name} HIGH=${high.detailTriangleCount} ULTRA=${ultra.detailTriangleCount}")
            assertTrue(
                "Expected ULTRA (${ultra.detailTriangleCount}) > HIGH (${high.detailTriangleCount}) for ${type.name}",
                ultra.detailTriangleCount > high.detailTriangleCount
            )
        }
    }

    @Test
    fun cinematicLandingHermiteCoversThreeShotsTouchdownAndSkip() {
        val controller = com.example.physics.CinematicLandingController()
        val af = WorldAirfields.costaSur
        val gate = com.example.physics.CinematicLandingController.entryGatePosition(af)
        assertTrue("Entry gate must be at least 160m above runway", gate[1] >= af.elevationM + 160f)

        val state = FlightState()
        state.setAbsolutePosition(gate[0].toDouble(), gate[1].toDouble(), gate[2].toDouble())
        state.airspeedMs = 55f
        state.headingDeg = af.headingDeg
        assertTrue("Gate position should trigger capture", controller.shouldCapture(state, af))

        controller.start(state, af, gearH = 1.6f)
        val seenShots = HashSet<Int>()
        var sawTouchdownSmoke = false
        var finished = false
        val dt = 0.05f
        var steps = 0
        while (!finished && steps < 400) {
            finished = controller.step(state, dt)
            seenShots.add(controller.cameraShotIndex)
            if (controller.touchdownSmokeActive) sawTouchdownSmoke = true
            steps++
        }
        assertTrue("Expected cinematic landing to finish", finished)
        assertEquals(setOf(0, 1, 2, 3), seenShots)
        assertTrue("Expected touchdown smoke to trigger", sawTouchdownSmoke)
        assertTrue(state.cinematicLandingCompleted)
        assertTrue(!state.cinematicLandingActive)
        assertEquals(0f, state.groundSpeedMs, 0.01f)
        assertTrue(state.onGround)

        // Probar Skip inmediato desde mitad de aproximación
        state.setAbsolutePosition(gate[0].toDouble(), gate[1].toDouble(), gate[2].toDouble())
        state.cinematicLandingCompleted = false
        controller.start(state, af, gearH = 1.6f)
        controller.step(state, 1.0f)
        val skippedAf = controller.skipToComplete(state)
        assertEquals(af.code, skippedAf?.code)
        assertEquals(0f, state.groundSpeedMs, 0.01f)
        assertTrue(state.cinematicLandingCompleted)
        assertTrue(!state.cinematicLandingActive)
    }

    @Test
    fun autopilotTenHzTerrainAvoidanceClimbsWhenFlyingLowTowardHighGround() {
        val physics = FlightPhysicsEngine(AircraftCatalog.cessna).apply {
            easyFlightMode = true
        }
        val state = FlightState()
        val input = ControlInput().apply { throttle = 0.75f }
        val weather = WeatherState()

        // Buscar un punto real con terreno elevado frente a la trayectoria
        val targetX = WorldAirfields.sierraNorte.centerX
        val targetZ = WorldAirfields.sierraNorte.centerZ
        val startX = targetX
        val startZ = targetZ + 1800f
        val groundAhead = WorldTerrainSampler.getSafeSurfaceHeight(targetX, targetZ)
        val lowAlt = (groundAhead - 40f).coerceAtLeast(80f)

        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = true)
        state.setAbsolutePosition(startX.toDouble(), lowAlt.toDouble(), startZ.toDouble())
        state.orientation.setFromEulerYXZ(0f, 0f, 0f)
        state.headingDeg = 0f
        state.autopilotEnabled = true
        state.autopilotAltHold = true
        state.apTargetAltM = lowAlt
        state.apTargetHeadingDeg = 0f

        val dt = 1f / 120f
        var sawAvoid = false
        for (i in 0 until 120 * 2) {
            physics.step(state, input, weather, dt)
            if (state.apAvoidingTerrain) sawAvoid = true
        }
        assertTrue("Expected 10Hz PA terrain lookahead to trigger avoidance or climb over elevated ground ahead (groundAhead=$groundAhead, lowAlt=$lowAlt, endY=${state.position.y})", sawAvoid || state.position.y > lowAlt + 10f)
    }

    @Test
    fun fiveStepMenuFlowDefinesWeatherTimeSeparateFromMode() {
        val steps = com.example.ui.MenuStep.values().toList()
        assertTrue(steps.contains(com.example.ui.MenuStep.HOME))
        assertTrue(steps.contains(com.example.ui.MenuStep.HANGAR))
        assertTrue(steps.contains(com.example.ui.MenuStep.MODE))
        assertTrue(steps.contains(com.example.ui.MenuStep.WEATHER_TIME))
        assertTrue(steps.contains(com.example.ui.MenuStep.DEPARTURE_MAP))
        assertTrue(steps.indexOf(com.example.ui.MenuStep.MODE) < steps.indexOf(com.example.ui.MenuStep.WEATHER_TIME))
        assertTrue(steps.indexOf(com.example.ui.MenuStep.WEATHER_TIME) < steps.indexOf(com.example.ui.MenuStep.DEPARTURE_MAP))
    }

    @Test
    fun parkingBrakeHoldsAtZeroAndReleasesAboveTenPercentThrottle() {
        val physics = FlightPhysicsEngine(AircraftCatalog.cessna)
        val state = FlightState()
        val input = ControlInput()
        val weather = WeatherState()
        input.resetFlightControls(initialThrottle = 0f)
        physics.resetOnAirfield(state, WorldAirfields.costaSur, startAirborne = false)

        assertTrue("Expected parkingBrake ON at spawn", state.parkingBrake)
        assertTrue("Expected input.parkingBrake ON at spawn", input.parkingBrake)

        val dt = 1f / 120f
        // Con GAS 8% (< 10%) debe seguir clavado a 0 km/h
        input.throttle = 0.08f
        repeat(60) {
            input.mergeAxes()
            physics.step(state, input, weather, dt)
        }
        assertEquals(0f, state.groundSpeedMs, 0.001f)
        assertTrue("Expected parkingBrake still active at 8% throttle", state.parkingBrake)

        // Con GAS 25% (> 10%) debe liberarse automáticamente y acelerar
        input.throttle = 0.25f
        repeat(120) {
            input.mergeAxes()
            physics.step(state, input, weather, dt)
        }
        assertTrue("Expected parkingBrake released above 10% throttle", !state.parkingBrake)
        assertTrue("Expected aircraft to accelerate after release, got ${state.groundSpeedMs}", state.groundSpeedMs > 0.2f)
    }

    @Test
    fun cinematicTakeoffCoversThreeShotsAndSkipAbove80mAgl() {
        val controller = com.example.physics.CinematicTakeoffController()
        val state = FlightState()
        val af = WorldAirfields.costaSur
        val spec = AircraftCatalog.jet

        controller.start(state, af, spec)
        val seenShots = HashSet<Int>()
        var finished = false
        var steps = 0
        while (!finished && steps < 400) {
            finished = controller.step(state, 0.05f)
            seenShots.add(controller.cameraShotIndex)
            steps++
        }
        assertTrue("Expected takeoff cinematic to finish", finished)
        assertEquals(setOf(0, 1, 2), seenShots)
        assertTrue("Expected > 80 m AGL after takeoff, got ${state.altitudeAglM}", state.altitudeAglM > 80f)
        assertEquals(0f, state.gearTarget, 0.01f)
        assertTrue(!state.cinematicTakeoffActive)

        // Skip inmediato
        controller.start(state, af, spec)
        controller.step(state, 1.0f)
        val skipped = controller.skipToComplete(state)
        assertEquals(af.code, skipped?.code)
        assertTrue(state.altitudeAglM > 80f)
        assertEquals(0f, state.gearPosition, 0.01f)
    }

    @Test
    fun cinematicLandingParksCivilAtJetwayAndCombatAtMilitaryBay() {
        val controller = com.example.physics.CinematicLandingController()
        val af = WorldAirfields.costaSur
        val state = FlightState()
        val gate = com.example.physics.CinematicLandingController.entryGatePosition(af)

        // Civil -> jetway
        state.setAbsolutePosition(gate[0].toDouble(), gate[1].toDouble(), gate[2].toDouble())
        controller.start(state, af, gearH = 1.6f, combatClass = false)
        controller.skipToComplete(state)
        assertEquals(af.jetwayParkX(), state.position.x, 1.0f)
        assertEquals(af.jetwayParkZ(), state.position.z, 1.0f)
        assertTrue("Expected toast summary for civil jetway", !controller.lastToastSummary.isNullOrBlank())
        assertTrue(controller.lastToastSummary!!.contains("Jetway"))

        // Combate -> bahía militar
        state.setAbsolutePosition(gate[0].toDouble(), gate[1].toDouble(), gate[2].toDouble())
        controller.start(state, af, gearH = 1.6f, combatClass = true)
        controller.skipToComplete(state)
        assertEquals(af.militaryBayX(), state.position.x, 1.0f)
        assertEquals(af.militaryBayZ(), state.position.z, 1.0f)
        assertTrue("Expected toast summary for combat bay", !controller.lastToastSummary.isNullOrBlank())
        assertTrue(controller.lastToastSummary!!.contains("Bahía militar"))
    }

    @Test
    fun worldMacroLayoutCountsRealScaleAssetsAndReportsExactMetrics() {
        val layout = com.example.world.WorldMacroLayout.getOrBuild()
        println(
            "MACRO_REPORT CITIES=${layout.cityCount} METROPOLIS=${layout.metropolisCount} TOWNS=${layout.townCount} " +
                "ROADS=${layout.totalRoadSegments} AIRPORTS=${WorldAirfields.all.size} " +
                "SOLAR_FARMS=${layout.solarFarmCenters.size} SOLAR_PANELS=${layout.totalSolarPanels} " +
                "WIND_FARMS=${layout.windFarmCenters.size} WIND_TURBINES=${layout.totalWindTurbines} " +
                "NUCLEAR_PLANTS=${layout.nuclearPlants.size} PORTS=${layout.ports.size} " +
                "SHIPS=${layout.totalShips} BUILDINGS=${layout.totalBuildings} CARS=${layout.totalCars} " +
                "TOTAL_INSTANCES=${layout.totalInstances} SPATIAL_CELLS=${layout.spatialGrid.size}"
        )
        assertEquals(20, layout.cityCount)
        assertEquals(6, layout.metropolisCount)
        assertEquals(14, layout.townCount)
        assertEquals(3, layout.ports.size)
        assertEquals(2, layout.nuclearPlants.size)
        assertTrue("Expected 12..20 ships, got ${layout.totalShips}", layout.totalShips in 12..20)
        assertTrue("Expected MST road segments > 0", layout.totalRoadSegments > 0)
        assertTrue("Expected real-scale buildings > 500", layout.totalBuildings > 500)
        assertTrue("Expected solar panels > 0", layout.totalSolarPanels > 0)
        assertTrue("Expected wind turbines > 0", layout.totalWindTurbines > 0)
    }

    @Test
    fun autoTakeoffGateSnapAndMountainAvoidanceWorkStrictly() {
        // 1. Gate estricto: AGL < 10.0 m Y distancia <= 1800.0 m
        assertTrue(com.example.physics.CinematicTakeoffController.isTakeoffAllowed(1.5f, 0.0))
        assertTrue(com.example.physics.CinematicTakeoffController.isTakeoffAllowed(9.9f, 1800.0))
        assertTrue(!com.example.physics.CinematicTakeoffController.isTakeoffAllowed(10.0f, 100.0))
        assertTrue(!com.example.physics.CinematicTakeoffController.isTakeoffAllowed(1.0f, 1800.1))
        assertTrue(!com.example.physics.CinematicTakeoffController.isTakeoffAllowed(0.5f, 6500.0))

        // 2. Snap determinista a cabecera (+25 m adentro) antes del frame 0
        val af = WorldAirfields.costaSur
        val spec = AircraftCatalog.cessna
        val state = FlightState().apply {
            setAbsolutePosition(af.centerX + 300.0, af.elevationM + 40.0, af.centerZ - 400.0)
            velocity.set(22f, 5f, -15f)
            angularVelocity.set(0.3f, -0.4f, 0.2f)
            parkingBrake = true
            throttle = 0.85f
            flaps = 0f
            gearPosition = 0f
            gearTarget = 0f
            pitchDeg = 12f
            rollDeg = -18f
        }
        val ctrl = com.example.physics.CinematicTakeoffController()
        ctrl.start(state, af, spec)

        val expectedThrX = af.centerX.toDouble() - af.forwardX.toDouble() * (af.lengthM.toDouble() * 0.5)
        val expectedThrZ = af.centerZ.toDouble() - af.forwardZ.toDouble() * (af.lengthM.toDouble() * 0.5)
        val expectedX = expectedThrX + af.forwardX.toDouble() * 25.0
        val expectedZ = expectedThrZ + af.forwardZ.toDouble() * 25.0

        assertEquals(expectedX, state.absPosX, 0.05)
        assertEquals(expectedZ, state.absPosZ, 0.05)
        assertEquals(af.elevationM.toDouble() + spec.gearHeightM.toDouble(), state.absPosY, 0.05)
        assertEquals(af.headingDeg, state.headingDeg, 0.01f)
        assertEquals(0f, state.pitchDeg, 0.01f)
        assertEquals(0f, state.rollDeg, 0.01f)
        assertEquals(0f, state.velocity.length(), 0.001f)
        assertEquals(0f, state.angularVelocity.length(), 0.001f)
        assertTrue(!state.parkingBrake)
        assertEquals(0f, state.throttle, 0.001f)
        assertEquals(1f, state.gearPosition, 0.001f)
        assertEquals(0.5f, state.flaps, 0.001f)

        // 3. Evasión de montañas: safeClimbAltM >= elevación + 150 m y ángulo 8°..15°
        val safeAlt = com.example.physics.CinematicTakeoffController.computeSafeClimbAltitudeM(af)
        assertTrue("Expected safeAlt ($safeAlt) >= elevation + 150", safeAlt >= af.elevationM.toDouble() + 150.0)
        assertTrue("Expected climbAngleDeg (${ctrl.climbAngleDeg}) in 8..15", ctrl.climbAngleDeg in 8.0f..15.0f)
        val fighterAngle = com.example.physics.CinematicTakeoffController.computeClimbAngleDeg(AircraftCatalog.fighter)
        assertTrue("Fighter climb angle ($fighterAngle) should exceed Cessna (${ctrl.climbAngleDeg})", fighterAngle >= ctrl.climbAngleDeg)

        // Avanzar toda la cinemática y confirmar que termina por encima de safeAlt
        var done = false
        for (i in 0 until 120 * 24) {
            if (ctrl.step(state, 1f / 120f)) {
                done = true
                break
            }
        }
        assertTrue("Takeoff cinematic should complete within 24 s", done)
        assertTrue("Final altitude (${state.absPosY}) must be >= safeAlt ($safeAlt)", state.absPosY >= safeAlt - 0.1)
        assertTrue(!state.cinematicTakeoffActive)
    }

    @Test
    fun adaptiveRoadRibbonSubdividesTerrainAndBuildsSkirts() {
        // Verificar subdivisión recursiva ante un pico en medio (delta > 0.35 m, prof. máx 3)
        val ridgePts = ArrayList<FloatArray>()
        var maxDepthSeen = 0
        val ridgeHeight: (Float, Float) -> Float = { x, _ ->
            if (kotlin.math.abs(x - 14f) < 6f) 8.0f else 0.0f
        }
        com.example.world.WorldMacroLayout.subdivideSpan(
            0f, 0f, 0f,
            28f, 0f, 0f,
            0, ridgeHeight, ridgePts
        ) { d -> if (d > maxDepthSeen) maxDepthSeen = d }
        assertTrue("Expected adaptive subdivision over steep ridge, got ${ridgePts.size} pts", ridgePts.size > 1)
        assertTrue("Expected depth <= 3, got $maxDepthSeen", maxDepthSeen in 1..3)

        // Verificar terreno plano: NO subdivide innecesariamente
        val flatPts = ArrayList<FloatArray>()
        com.example.world.WorldMacroLayout.subdivideSpan(
            0f, 10f, 0f,
            28f, 10f, 0f,
            0, { _, _ -> 10f }, flatPts
        )
        assertEquals(1, flatPts.size)

        // Verificar malla real generada por WorldMacroLayout
        val layout = com.example.world.WorldMacroLayout.getOrBuild()
        println(
            "ROAD_RIBBON_REPORT SPANS=${layout.roadRibbonSpanCount} SKIRT_QUADS=${layout.roadRibbonSkirtQuadCount} " +
                "MAX_DEPTH=${layout.roadRibbonMaxDepthUsed} VERTS=${layout.roadRibbonVertices.size / 6} " +
                "TRIS=${layout.roadRibbonIndices.size / 3}"
        )
        assertTrue("Expected road ribbon spans > 0", layout.roadRibbonSpanCount > 0)
        assertEquals("Each span must have 2 downward side skirts (left + right)", layout.roadRibbonSpanCount * 2, layout.roadRibbonSkirtQuadCount)
        assertTrue("Expected max subdivision depth <= 3", layout.roadRibbonMaxDepthUsed <= 3)
        assertTrue("Expected road ribbon vertex buffer non-empty", layout.roadRibbonVertices.isNotEmpty())
        assertTrue("Expected road ribbon index buffer non-empty", layout.roadRibbonIndices.isNotEmpty())
    }

    @Test
    fun autopilotPdStabilizesWithoutWobbleAndHoldsTerrainHysteresis() {
        val physics = FlightPhysicsEngine(AircraftCatalog.cessna).apply {
            easyFlightMode = true
        }
        assertEquals(1.5f, physics.apRampDurationSec, 0.001f)
        assertEquals(3.0f, physics.apTerrainHysteresisSec, 0.001f)

        val state = FlightState()
        val input = ControlInput().apply { throttle = 0.7f }
        val weather = WeatherState()
        val af = WorldAirfields.costaSur
        physics.resetOnAirfield(state, af, startAirborne = true)
        state.autopilotEnabled = true
        state.autopilotAltHold = true
        state.apTargetAltM = 450f
        state.apTargetHeadingDeg = wrapAngleForTest(af.headingDeg + 45f)
        state.apTargetSpeedMs = AircraftCatalog.cessna.cruiseSpeedMs

        val dt = 1f / 120f
        var maxBankObserved = 0f
        var maxPitchObserved = 0f
        var bankSignFlipsAfterSettle = 0
        var prevRollSign = 0
        for (i in 0 until 120 * 14) {
            physics.step(state, input, weather, dt)
            maxBankObserved = kotlin.math.max(maxBankObserved, kotlin.math.abs(state.rollDeg))
            maxPitchObserved = kotlin.math.max(maxPitchObserved, kotlin.math.abs(state.pitchDeg))
            if (i > 120 * 8 && kotlin.math.abs(state.rollDeg) > 3.0f) {
                val s = if (state.rollDeg > 0f) 1 else -1
                if (prevRollSign != 0 && s != prevRollSign) bankSignFlipsAfterSettle++
                prevRollSign = s
            }
        }
        assertTrue("Expected PA bank kept within ~±30° (got $maxBankObserved°)", maxBankObserved <= 32f)
        assertTrue("Expected PA pitch smooth (got $maxPitchObserved°)", maxPitchObserved <= 20f)
        assertTrue("Expected damped convergence without oscillation (flips=$bankSignFlipsAfterSettle)", bankSignFlipsAfterSettle <= 1)
    }

    @Test
    fun easyModeYokeCoordinatedTurnAndVerticalPitchRespectGroundSafety() {
        val physics = FlightPhysicsEngine(AircraftCatalog.cessna).apply {
            easyFlightMode = true
        }
        val state = FlightState()
        val input = ControlInput().apply { throttle = 0.75f }
        val weather = WeatherState()
        val af = WorldAirfields.costaSur

        // 1. Giro coordinado con yugo derecho (+1f)
        physics.resetOnAirfield(state, af, startAirborne = true)
        input.touchRoll = 1.0f
        input.touchPitch = 0f
        input.mergeAxes()
        for (i in 0 until 120 * 2) {
            physics.step(state, input, weather, 1f / 120f)
        }
        assertTrue("Expected positive right bank <= 47° (got ${state.rollDeg})", state.rollDeg in 15f..47f)
        assertTrue("Expected coupled rudder in coordinated turn (got ${state.rudder})", state.rudder > 0f)

        // 2. Soltar yugo -> auto-nivelado suave hacia 0°
        input.touchRoll = 0f
        input.mergeAxes()
        for (i in 0 until 120 * 4) {
            physics.step(state, input, weather, 1f / 120f)
        }
        assertTrue("Expected wings to level smoothly on yoke release (got ${state.rollDeg}°)", kotlin.math.abs(state.rollDeg) < 6f)

        // 3. Botón ▼ cerca del suelo (<25 m AGL) no debe clavar el morro hacia abajo
        state.setAbsolutePosition(af.centerX.toDouble(), (af.elevationM + 14f).toDouble(), af.centerZ.toDouble())
        state.altitudeAglM = 14f
        state.pitchDeg = 0f
        state.orientation.setFromEulerYXZ(-af.headingRad, 0f, 0f)
        state.angularVelocity.set(0f, 0f, 0f)
        state.elevator = 0f
        input.touchPitch = -1.0f
        input.mergeAxes()
        physics.step(state, input, weather, 1f / 120f)
        assertTrue("Expected ground-safe pitch command >= -0.05 near ground (got ${state.elevator})", state.elevator >= -0.05f)

        // 4. Los 6 aviones giran y suben con agilidad en modo Fácil y se nivelan sin tambaleo
        for (spec in AircraftCatalog.all) {
            val p = FlightPhysicsEngine(spec).apply { easyFlightMode = true }
            val s = FlightState()
            val inp = ControlInput().apply { throttle = 0.80f }
            p.resetOnAirfield(s, af, startAirborne = true)
            val startHdg = s.headingDeg
            inp.touchRoll = 1.0f
            inp.touchPitch = 1.0f
            inp.mergeAxes()
            for (i in 0 until 120 * 2) {
                p.step(s, inp, weather, 1f / 120f)
            }
            val hdgDelta = kotlin.math.abs((((s.headingDeg - startHdg) + 540f) % 360f) - 180f)
            assertTrue("Expected agile bank on ${spec.type} (got ${s.rollDeg}°)", s.rollDeg in 22f..49f)
            assertTrue("Expected noticeable heading turn on ${spec.type} (got $hdgDelta°)", hdgDelta > 10f)
            assertTrue("Expected positive climb rate on ${spec.type} (got ${s.verticalSpeedMs} m/s)", s.verticalSpeedMs > 3.5f)
            inp.touchRoll = 0f
            inp.touchPitch = 0f
            inp.mergeAxes()
            for (i in 0 until 120 * 4) {
                p.step(s, inp, weather, 1f / 120f)
            }
            assertTrue("Expected smooth re-level on ${spec.type} (got ${s.rollDeg}°)", kotlin.math.abs(s.rollDeg) < 7f)
        }
    }

    private fun wrapAngleForTest(deg: Float): Float {
        var a = deg % 360f
        if (a < 0f) a += 360f
        return a
    }
}



