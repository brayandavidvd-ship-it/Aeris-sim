package com.example.world

import com.example.physics.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Distribución macro determinista del mundo a escala física real (en metros):
 * - 20 núcleos urbanos (6 metrópolis gigantes de radio 1.2–1.9 km + 14 ciudades/pueblos).
 * - Red vial MST + aristas extra conectando aeródromos, ciudades, puertos y plantas de energía.
 * - 3 puertos grandes, 16 buques de escala real cerca de la costa, 2 plantas nucleares,
 *   granjas solares (200–500 m) y parques eólicos (torres 75–110 m, aspas 40–50 m).
 * - Spatial Hash Grid de 1.5 km × 1.5 km para culling rápido en Double floating origin.
 */
class WorldMacroLayout private constructor() {

    enum class CityTier { METROPOLIS, SECONDARY }

    data class CityNode(
        val id: Int,
        val name: String,
        val x: Float,
        val z: Float,
        val radiusM: Float,
        val tier: CityTier,
        val yawRad: Float
    )

    data class RoadSegment(
        val x: Float,
        val y: Float,
        val z: Float,
        val yawRad: Float,
        val lengthM: Float,
        val widthM: Float
    )

    data class PortSpec(
        val name: String,
        val x: Float,
        val z: Float,
        val yawRad: Float,
        val lengthM: Float
    )

    data class NuclearPlantSpec(
        val name: String,
        val x: Float,
        val z: Float,
        val yawRad: Float,
        val towerCount: Int
    )

    data class ShipSpec(
        val x: Float,
        val z: Float,
        val yawRad: Float,
        val lengthM: Float,
        val speed: Float,
        val kind: Int // 0 = carguero contenedores, 1 = petrolero, 2 = ferry
    )

    data class SpatialCellKey(val cx: Int, val cz: Int)

    /** Grupo ligero de instancias por celda espacial (Double center para floating origin). */
    class SpatialInstanceChunk(
        val key: SpatialCellKey,
        val centerX: Double,
        val centerZ: Double,
        val count: Int
    )

    lateinit var cities: List<CityNode>
        private set
    lateinit var ports: List<PortSpec>
        private set
    lateinit var nuclearPlants: List<NuclearPlantSpec>
        private set
    lateinit var ships: List<ShipSpec>
        private set
    lateinit var roadSegments: List<RoadSegment>
        private set
    lateinit var solarFarmCenters: List<Pair<Float, Float>>
        private set
    lateinit var windFarmCenters: List<Triple<Float, Float, Int>>
        private set

    // Buffers planos listos para VBOs instanciados (posScale = 4 floats, rotTint = 4 floats)
    lateinit var housePos: FloatArray; private set
    lateinit var houseRot: FloatArray; private set
    lateinit var midRisePos: FloatArray; private set
    lateinit var midRiseRot: FloatArray; private set
    lateinit var skyscraperAPos: FloatArray; private set
    lateinit var skyscraperARot: FloatArray; private set
    lateinit var skyscraperBPos: FloatArray; private set
    lateinit var skyscraperBRot: FloatArray; private set
    lateinit var roadPos: FloatArray; private set
    lateinit var roadRot: FloatArray; private set
    lateinit var carPos: FloatArray; private set
    lateinit var carRot: FloatArray; private set
    lateinit var solarPos: FloatArray; private set
    lateinit var solarRot: FloatArray; private set
    lateinit var windTowerPos: FloatArray; private set
    lateinit var windTowerRot: FloatArray; private set
    lateinit var windBladePos: FloatArray; private set
    lateinit var windBladeRot: FloatArray; private set
    lateinit var coolingTowerPos: FloatArray; private set
    lateinit var coolingTowerRot: FloatArray; private set
    lateinit var reactorDomePos: FloatArray; private set
    lateinit var reactorDomeRot: FloatArray; private set
    lateinit var steamPlumePos: FloatArray; private set
    lateinit var steamPlumeRot: FloatArray; private set
    lateinit var dockPos: FloatArray; private set
    lateinit var dockRot: FloatArray; private set
    lateinit var cargoShipPos: FloatArray; private set
    lateinit var cargoShipRot: FloatArray; private set
    lateinit var tankerShipPos: FloatArray; private set
    lateinit var tankerShipRot: FloatArray; private set
    lateinit var wakePos: FloatArray; private set
    lateinit var wakeRot: FloatArray; private set

    // Malla continua de carreteras conformada al terreno (subdivisión adaptativa + faldones 1.8 m)
    lateinit var roadRibbonVertices: FloatArray; private set
    lateinit var roadRibbonIndices: IntArray; private set
    var roadRibbonSpanCount = 0; private set
    var roadRibbonMaxDepthUsed = 0; private set
    var roadRibbonSkirtQuadCount = 0; private set

    // Conteos de verificación
    val spatialGrid = HashMap<SpatialCellKey, Int>(128)
    var cityCount = 0; private set
    var metropolisCount = 0; private set
    var townCount = 0; private set
    var totalRoadSegments = 0; private set
    var totalSolarPanels = 0; private set
    var totalWindTurbines = 0; private set
    var totalShips = 0; private set
    var totalBuildings = 0; private set
    var totalInstances = 0; private set
    var totalCars = 0; private set

    companion object {
        const val CELL_SIZE_M = 1500f
        const val SEED = 428173
        const val ROAD_BASE_STEP_M = 28.0f
        const val ROAD_SUBDIV_TOLERANCE_M = 0.35f
        const val ROAD_MAX_SUBDIV_DEPTH = 3
        const val ROAD_SURFACE_OFFSET_M = 0.48f
        const val ROAD_SKIRT_DEPTH_M = 1.8f
        const val ROAD_HALF_WIDTH_M = 5.5f

        /** Subdivisión adaptativa recursiva de un tramo de carretera usando una función de altura. */
        fun subdivideSpan(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            depth: Int,
            heightFn: (Float, Float) -> Float,
            outPoints: MutableList<FloatArray>,
            onDepthUsed: (Int) -> Unit = {}
        ) {
            onDepthUsed(depth)
            if (depth < ROAD_MAX_SUBDIV_DEPTH) {
                val mx = (ax + bx) * 0.5f
                val mz = (az + bz) * 0.5f
                val my = heightFn(mx, mz)
                val linearMid = (ay + by) * 0.5f
                if (abs(my - linearMid) > ROAD_SUBDIV_TOLERANCE_M) {
                    subdivideSpan(ax, ay, az, mx, my, mz, depth + 1, heightFn, outPoints, onDepthUsed)
                    subdivideSpan(mx, my, mz, bx, by, bz, depth + 1, heightFn, outPoints, onDepthUsed)
                    return
                }
            }
            outPoints.add(floatArrayOf(bx, by, bz))
        }

        @Volatile private var cached: WorldMacroLayout? = null

        fun getOrBuild(): WorldMacroLayout {
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                val built = WorldMacroLayout().also { it.buildInternal() }
                cached = built
                return built
            }
        }

        private fun hash(seed: Int): Float {
            var x = seed
            x = (x xor 61) xor (x ushr 16)
            x += x shl 3
            x = x xor (x ushr 4)
            x *= 0x27d4eb2d
            x = x xor (x ushr 15)
            return ((x and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat())
        }

        private fun cellKey(x: Float, z: Float): SpatialCellKey =
            SpatialCellKey(kotlin.math.floor(x / CELL_SIZE_M).toInt(), kotlin.math.floor(z / CELL_SIZE_M).toInt())

        private fun isSafeLandSpot(x: Float, z: Float, tmpNormal: Vec3): Boolean {
            val h = WorldTerrainSampler.getHeight(x, z)
            if (h < WorldTerrainSampler.SEA_LEVEL + 3.0f) return false
            WorldTerrainSampler.computeNormal(x, z, 14f, tmpNormal)
            if (tmpNormal.y < 0.85f) return false
            // Evitar invadir cualquier pista o zona de aproximación
            for (af in WorldAirfields.all) {
                val dx = x - af.centerX
                val dz = z - af.centerZ
                val along = abs(dx * af.forwardX + dz * af.forwardZ)
                val across = abs(dx * af.rightX + dz * af.rightZ)
                if (along < af.lengthM * 0.65f + 260f && across < af.widthM * 0.5f + 310f) return false
            }
            return true
        }
    }

    private fun push(
        p: ArrayList<Float>, r: ArrayList<Float>,
        x: Float, y: Float, z: Float, scale: Float,
        yawRad: Float, phaseOrSpeed: Float, hScale: Float, tint: Float
    ) {
        p.add(x); p.add(y); p.add(z); p.add(scale)
        r.add(yawRad); r.add(phaseOrSpeed); r.add(hScale); r.add(tint)
        val key = cellKey(x, z)
        spatialGrid[key] = (spatialGrid[key] ?: 0) + 1
    }

    private fun buildInternal() {
        val tmpNormal = Vec3()
        var s = SEED

        // 1. 20 núcleos urbanos deterministas (6 metrópolis gigantes + 14 ciudades/pueblos)
        val cityDefs = listOf(
            // 6 Metrópolis gigantes (radio 1.2–1.9 km)
            CityNode(0, "Puerto Capital", 1450f, 950f, 1650f, CityTier.METROPOLIS, 0f),
            CityNode(1, "Bahía Central", 1950f, -1500f, 1380f, CityTier.METROPOLIS, 0.25f),
            CityNode(2, "Sierra Alta", 4800f, -8400f, 1520f, CityTier.METROPOLIS, 0.61f),
            CityNode(3, "Esmeralda Norte", -10400f, -16200f, 1460f, CityTier.METROPOLIS, -0.45f),
            CityNode(4, "Meseta Dorada", 20400f, -5200f, 1780f, CityTier.METROPOLIS, 0.0f),
            CityNode(5, "Valle del Volcán", 9800f, -16800f, 1420f, CityTier.METROPOLIS, 0.52f),
            // 14 Ciudades secundarias y pueblos (radio 450–850 m)
            CityNode(6, "Villa del Faro", -680f, 2150f, 620f, CityTier.SECONDARY, 0.15f),
            CityNode(7, "San Marcos Costa", 820f, 3800f, 700f, CityTier.SECONDARY, -0.1f),
            CityNode(8, "El Mirador", 1600f, -4300f, 580f, CityTier.SECONDARY, 0.4f),
            CityNode(9, "Pinar Sur", 4200f, -600f, 640f, CityTier.SECONDARY, 0.2f),
            CityNode(10, "Las Lomas", 6100f, -5200f, 600f, CityTier.SECONDARY, 0.3f),
            CityNode(11, "Puerto Azul", -3850f, 3650f, 680f, CityTier.SECONDARY, 0.32f),
            CityNode(12, "Cala Blanca", -2800f, 1100f, 520f, CityTier.SECONDARY, -0.25f),
            CityNode(13, "Ribera Verde", -14200f, -18200f, 660f, CityTier.SECONDARY, 0.5f),
            CityNode(14, "Isla Jade", -11400f, -18800f, 540f, CityTier.SECONDARY, 0.1f),
            CityNode(15, "Cañón Oeste", 15800f, -6800f, 690f, CityTier.SECONDARY, 0.0f),
            CityNode(16, "Roca Roja", 18400f, -9600f, 620f, CityTier.SECONDARY, 0.12f),
            CityNode(17, "Estepa Este", 24200f, -9200f, 750f, CityTier.SECONDARY, 0.05f),
            CityNode(18, "Cumbre Norte", 13200f, -15200f, 640f, CityTier.SECONDARY, -0.35f),
            CityNode(19, "Brisa Marina", 3600f, 3100f, 590f, CityTier.SECONDARY, 0.22f)
        )
        cities = cityDefs
        cityCount = cities.size
        metropolisCount = cities.count { it.tier == CityTier.METROPOLIS }
        townCount = cities.count { it.tier == CityTier.SECONDARY }

        // 2. 3 Puertos grandes costeros/lacustres
        ports = listOf(
            PortSpec("Puerto Costa Sur", -1250f, 180f, 0f, 280f),
            PortSpec("Puerto Bahía Azul", -5450f, 2350f, 0.30f, 220f),
            PortSpec("Puerto Lago Esmeralda", -13150f, -16250f, 0.55f, 200f)
        )

        // 3. 2 Plantas Nucleares (torres hiperbólicas 110–150 m + domo reactor + vapor)
        nuclearPlants = listOf(
            NuclearPlantSpec("Central Nuclear Costa", 2950f, 1950f, 0.20f, 3),
            NuclearPlantSpec("Central Nuclear Meseta", 17400f, -3400f, 0.0f, 2)
        )

        // 4. Granjas solares (200–500 m) y parques eólicos (torres 75–110 m)
        solarFarmCenters = listOf(
            Pair(2600f, -520f),
            Pair(5600f, -9100f),
            Pair(19200f, -4300f),
            Pair(12900f, -19500f),
            Pair(-3900f, 4300f)
        )
        windFarmCenters = listOf(
            Triple(-2300f, -2400f, 6),
            Triple(2600f, -4600f, 7),
            Triple(7800f, -7200f, 7),
            Triple(14200f, -10800f, 6),
            Triple(11200f, -14200f, 6)
        )

        // Listas de instancia
        val hP = ArrayList<Float>(4096); val hR = ArrayList<Float>(4096)
        val mP = ArrayList<Float>(2048); val mR = ArrayList<Float>(2048)
        val saP = ArrayList<Float>(1024); val saR = ArrayList<Float>(1024)
        val sbP = ArrayList<Float>(1024); val sbR = ArrayList<Float>(1024)
        val rdP = ArrayList<Float>(2048); val rdR = ArrayList<Float>(2048)
        val cP = ArrayList<Float>(2048); val cR = ArrayList<Float>(2048)
        val solP = ArrayList<Float>(2048); val solR = ArrayList<Float>(2048)
        val wtP = ArrayList<Float>(512); val wtR = ArrayList<Float>(512)
        val wbP = ArrayList<Float>(512); val wbR = ArrayList<Float>(512)
        val ctP = ArrayList<Float>(64); val ctR = ArrayList<Float>(64)
        val dmP = ArrayList<Float>(64); val dmR = ArrayList<Float>(64)
        val stmP = ArrayList<Float>(256); val stmR = ArrayList<Float>(256)
        val dkP = ArrayList<Float>(64); val dkR = ArrayList<Float>(64)
        val csP = ArrayList<Float>(128); val csR = ArrayList<Float>(128)
        val tsP = ArrayList<Float>(128); val tsR = ArrayList<Float>(128)
        val wkP = ArrayList<Float>(256); val wkR = ArrayList<Float>(256)

        // 5. Poblar las 20 ciudades con cuadrícula ortogonal y escala real
        for (city in cities) {
            val isMetro = city.tier == CityTier.METROPOLIS
            val step = if (isMetro) 115f else 68f
            val rings = kotlin.math.ceil(city.radiusM / step).toInt()
            val cyaw = cos(city.yawRad); val syaw = sin(city.yawRad)
            for (gx in -rings..rings) {
                for (gz in -rings..rings) {
                    s += 19
                    val localX = gx * step
                    val localZ = gz * step
                    val dist = hypot(localX, localZ)
                    if (dist > city.radiusM) continue
                    // Dejar avenidas ortogonales libres (y parques centrales en metrópolis)
                    if (isMetro && (gx % 4 == 0 && gz % 4 == 0 && dist > 180f)) continue
                    val dropProb = if (isMetro) 0.18f else 0.30f
                    if (hash(s) < dropProb) continue

                    val wx = city.x + localX * cyaw - localZ * syaw + (hash(s + 1) - 0.5f) * 14f
                    val wz = city.z + localX * syaw + localZ * cyaw + (hash(s + 2) - 0.5f) * 14f
                    if (!isSafeLandSpot(wx, wz, tmpNormal)) continue

                    val wy = WorldTerrainSampler.getHeight(wx, wz)
                    val core = (1f - (dist / city.radiusM)).coerceIn(0f, 1f)
                    val rot = city.yawRad + (if (hash(s + 3) > 0.5f) 0f else PI.toFloat() * 0.5f)
                    val tint = hash(s + 4)

                    if (isMetro && core > 0.62f && hash(s + 5) > 0.25f) {
                        // Rascacielos real: 28–55 m de base, 80–280 m de alto
                        val baseScale = 0.78f + hash(s + 6) * 0.62f
                        val hScale = (0.55f + core * 1.15f) * (0.78f + hash(s + 7) * 0.65f)
                        if (hash(s + 8) > 0.45f) {
                            push(saP, saR, wx, wy - 2.0f, wz, baseScale, rot, 0f, hScale.coerceIn(0.6f, 1.85f), tint)
                        } else {
                            push(sbP, sbR, wx, wy - 2.0f, wz, baseScale, rot, 0f, hScale.coerceIn(0.6f, 1.75f), tint)
                        }
                    } else if (core > (if (isMetro) 0.28f else 0.72f) && hash(s + 9) > 0.35f) {
                        // Edificios medianos / centros comerciales (35–80 m base, 14–32 m alto)
                        val baseScale = 0.75f + hash(s + 10) * 0.55f
                        val hScale = 0.70f + hash(s + 11) * 0.75f
                        push(mP, mR, wx, wy - 1.5f, wz, baseScale, rot, 0f, hScale, tint)
                    } else {
                        // Casas residenciales reales (6–12 m base, 4–9 m alto)
                        val baseScale = 0.80f + hash(s + 12) * 0.65f
                        val hScale = 0.75f + hash(s + 13) * 0.60f
                        push(hP, hR, wx, wy - 0.8f, wz, baseScale, rot, 0f, hScale, tint)
                    }
                }
            }
        }

        // 6. Red de carreteras MST + aristas extra conectando aeródromos, 20 ciudades, puertos y plantas
        val graphNodes = ArrayList<Pair<Float, Float>>()
        WorldAirfields.all.forEach { graphNodes.add(it.centerX to it.centerZ) }
        cities.forEach { graphNodes.add(it.x to it.z) }
        ports.forEach { graphNodes.add(it.x to it.z) }
        nuclearPlants.forEach { graphNodes.add(it.x to it.z) }
        solarFarmCenters.forEach { graphNodes.add(it.first to it.second) }

        val edges = buildMstPlusExtras(graphNodes)
        val segList = ArrayList<RoadSegment>(512)
        val rbVerts = ArrayList<Float>(16384)
        val rbInds = ArrayList<Int>(16384)
        var spanCount = 0
        var skirtQuads = 0
        var maxDepthUsed = 0

        fun pushRbVertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float): Int {
            val idx = rbVerts.size / 6
            rbVerts.add(x); rbVerts.add(y); rbVerts.add(z)
            rbVerts.add(nx); rbVerts.add(ny); rbVerts.add(nz)
            return idx
        }

        fun addRbQuad(
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            x4: Float, y4: Float, z4: Float
        ) {
            val ux = x2 - x1; val uy = y2 - y1; val uz = z2 - z1
            val vx = x3 - x1; val vy = y3 - y1; val vz = z3 - z1
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) { nx /= len; ny /= len; nz /= len } else { ny = 1f }
            val i0 = pushRbVertex(x1, y1, z1, nx, ny, nz)
            val i1 = pushRbVertex(x2, y2, z2, nx, ny, nz)
            val i2 = pushRbVertex(x3, y3, z3, nx, ny, nz)
            val i3 = pushRbVertex(x4, y4, z4, nx, ny, nz)
            rbInds.add(i0); rbInds.add(i1); rbInds.add(i2)
            rbInds.add(i0); rbInds.add(i2); rbInds.add(i3)
        }

        val heightFn: (Float, Float) -> Float = { x, z -> WorldTerrainSampler.getHeight(x, z) }
        val spanPts = ArrayList<FloatArray>(512)

        for ((aIdx, bIdx) in edges) {
            val (ax, az) = graphNodes[aIdx]
            val (bx, bz) = graphNodes[bIdx]
            val dx = bx - ax
            val dz = bz - az
            val dist = hypot(dx, dz)
            if (dist < 120f) continue
            val yaw = atan2(dx, dz)
            val fwdX = dx / dist
            val fwdZ = dz / dist
            // Vector derecho horizontal perpendicular a fwd: (fwdX, fwdZ) x (+Y) = (-fwdZ, fwdX)
            val rightX = -fwdZ
            val rightZ = fwdX

            // Segmentos lógicos y tráfico vehicular (se mantienen para minimapa y autos instanciados)
            val carSteps = (dist / 220f).toInt().coerceIn(2, 24)
            val carSegLen = dist / carSteps
            for (i in 0 until carSteps) {
                val t = (i + 0.5f) / carSteps
                val sx = ax + dx * t
                val sz = az + dz * t
                val sy = WorldTerrainSampler.getHeight(sx, sz)
                if (sy < WorldTerrainSampler.SEA_LEVEL + 1.0f) continue
                if (WorldAirfields.findRunwayUnder(sx, sz) != null) continue
                val rSeg = RoadSegment(sx, sy + ROAD_SURFACE_OFFSET_M, sz, yaw, carSegLen + 14f, ROAD_HALF_WIDTH_M * 2f)
                segList.add(rSeg)
                push(rdP, rdR, rSeg.x, rSeg.y, rSeg.z, rSeg.lengthM / 200f, yaw, 0f, 1f, 0.5f)
                if (i % 2 == 0) {
                    s += 11
                    val lane = if (hash(s) > 0.5f) 2.5f else -2.5f
                    val perpX = cos(yaw)
                    val perpZ = -sin(yaw)
                    val spd = 0.08f + hash(s + 1) * 0.14f
                    push(cP, cR, sx + perpX * lane, sy + ROAD_SURFACE_OFFSET_M + 0.25f, sz + perpZ * lane, 1f, yaw, spd, 1f, hash(s + 2))
                }
            }

            // Cinta continua adaptativa (paso base <= 28 m, subdivisión recursiva profundidad 3 si delta > 0.35 m)
            val baseSteps = max(1, kotlin.math.ceil(dist / ROAD_BASE_STEP_M).toInt())
            spanPts.clear()
            var px0 = ax
            var pz0 = az
            var py0 = heightFn(px0, pz0)
            spanPts.add(floatArrayOf(px0, py0, pz0))
            for (stepIdx in 1..baseSteps) {
                val t = stepIdx.toFloat() / baseSteps.toFloat()
                val px1 = ax + dx * t
                val pz1 = az + dz * t
                val py1 = heightFn(px1, pz1)
                subdivideSpan(px0, py0, pz0, px1, py1, pz1, 0, heightFn, spanPts) { d ->
                    if (d > maxDepthUsed) maxDepthUsed = d
                }
                px0 = px1; py0 = py1; pz0 = pz1
            }

            var prevValid = false
            var p0Lx = 0f; var p0Ly = 0f; var p0Lz = 0f
            var p0Rx = 0f; var p0Ry = 0f; var p0Rz = 0f

            for (pt in spanPts) {
                val cx = pt[0]
                val cy = pt[1]
                val cz = pt[2]
                val onLand = cy >= WorldTerrainSampler.SEA_LEVEL + 0.8f && WorldAirfields.findRunwayUnder(cx, cz) == null
                if (!onLand) {
                    prevValid = false
                    continue
                }
                val lx = cx - rightX * ROAD_HALF_WIDTH_M
                val lz = cz - rightZ * ROAD_HALF_WIDTH_M
                val rx = cx + rightX * ROAD_HALF_WIDTH_M
                val rz = cz + rightZ * ROAD_HALF_WIDTH_M
                val ly = max(cy, heightFn(lx, lz)) + ROAD_SURFACE_OFFSET_M
                val ry = max(cy, heightFn(rx, rz)) + ROAD_SURFACE_OFFSET_M

                if (prevValid) {
                    // Superficie superior de asfalto CCW (+Y)
                    addRbQuad(
                        p0Lx, p0Ly, p0Lz,
                        p0Rx, p0Ry, p0Rz,
                        rx, ry, rz,
                        lx, ly, lz
                    )
                    // Faldón izquierdo (-right outward, 1.8 m hacia abajo)
                    addRbQuad(
                        p0Lx, p0Ly, p0Lz,
                        lx, ly, lz,
                        lx, ly - ROAD_SKIRT_DEPTH_M, lz,
                        p0Lx, p0Ly - ROAD_SKIRT_DEPTH_M, p0Lz
                    )
                    // Faldón derecho (+right outward, 1.8 m hacia abajo)
                    addRbQuad(
                        p0Rx, p0Ry, p0Rz,
                        p0Rx, p0Ry - ROAD_SKIRT_DEPTH_M, p0Rz,
                        rx, ry - ROAD_SKIRT_DEPTH_M, rz,
                        rx, ry, rz
                    )
                    spanCount++
                    skirtQuads += 2
                }
                p0Lx = lx; p0Ly = ly; p0Lz = lz
                p0Rx = rx; p0Ry = ry; p0Rz = rz
                prevValid = true
            }
        }
        roadSegments = segList
        totalRoadSegments = segList.size
        roadRibbonVertices = rbVerts.toFloatArray()
        roadRibbonIndices = rbInds.toIntArray()
        roadRibbonSpanCount = spanCount
        roadRibbonSkirtQuadCount = skirtQuads
        roadRibbonMaxDepthUsed = maxDepthUsed

        // 7. Parques solares (200–500 m de extensión por parque)
        for ((scx, scz) in solarFarmCenters) {
            val baseY = WorldTerrainSampler.getSafeSurfaceHeight(scx, scz)
            if (baseY < WorldTerrainSampler.SEA_LEVEL + 3f) continue
            for (gx in -5..5) {
                for (gz in -4..4) {
                    s += 7
                    val px = scx + gx * 36f
                    val pz = scz + gz * 28f
                    val py = WorldTerrainSampler.getHeight(px, pz)
                    if (py < WorldTerrainSampler.SEA_LEVEL + 2.5f) continue
                    if (WorldAirfields.findRunwayUnder(px, pz) != null) continue
                    push(solP, solR, px, py + 0.25f, pz, 1.0f, 0.18f, 0f, 1f, hash(s))
                }
            }
        }

        // 8. Parques eólicos (torres reales 75–110 m, aspas 40–50 m girando en GPU)
        for ((wcx, wcz, cnt) in windFarmCenters) {
            for (i in 0 until cnt) {
                for (j in 0 until 2) {
                    s += 29
                    val wx = wcx + i * 240f + (hash(s) - 0.5f) * 35f
                    val wz = wcz + j * 250f + (hash(s + 1) - 0.5f) * 35f
                    val wy = WorldTerrainSampler.getHeight(wx, wz)
                    if (wy < WorldTerrainSampler.SEA_LEVEL + 4f) continue
                    val scale = 0.85f + hash(s + 2) * 0.35f // 76–108 m de altura
                    val yaw = 0.45f + hash(s + 3) * 0.35f
                    val spd = 0.7f + hash(s + 4) * 0.8f
                    val phase = hash(s + 5)
                    push(wtP, wtR, wx, wy - 1.2f, wz, scale, yaw, spd, scale, phase)
                    push(wbP, wbR, wx, wy + 86f * scale, wz, scale, yaw, spd, scale, phase)
                }
            }
        }

        // 9. Plantas nucleares (torres hiperbólicas 110–150 m + domo reactor + columnas de vapor GPU)
        for (np in nuclearPlants) {
            val baseY = WorldTerrainSampler.getSafeSurfaceHeight(np.x, np.z)
            for (t in 0 until np.towerCount) {
                s += 17
                val tx = np.x + (t - (np.towerCount - 1) * 0.5f) * 145f
                val tz = np.z
                val hScale = 0.88f + hash(s) * 0.25f // 115–145 m
                push(ctP, ctR, tx, baseY - 2f, tz, 1.0f, np.yawRad, 0f, hScale, hash(s + 1))
                // 4 puffs de vapor ascendentes por torre (animados en vertex shader, 0% CPU)
                for (pIdx in 0 until 4) {
                    push(stmP, stmR, tx, baseY + 130f * hScale, tz, 1.0f, 0f, 0.35f + pIdx * 0.1f, 1.0f, pIdx * 0.25f)
                }
            }
            push(dmP, dmR, np.x - 165f, baseY - 1.5f, np.z + 115f, 1.0f, np.yawRad, 0f, 1.0f, 0.4f)
            push(dmP, dmR, np.x - 75f, baseY - 1.5f, np.z + 130f, 0.85f, np.yawRad, 0f, 0.9f, 0.6f)
        }

        // 10. 3 Puertos grandes (120–300 m) y 16 buques de escala real cerca de la costa y rutas habituales
        for (p in ports) {
            push(dkP, dkR, p.x, WorldTerrainSampler.SEA_LEVEL + 0.8f, p.z, p.lengthM / 220f, p.yawRad, 0f, 1f, 0.5f)
        }

        val shipList = ArrayList<ShipSpec>(18)
        val coastalZones = arrayOf(
            // Frente a Costa Sur y Bahía Azul (visible en despegue/aproximación habitual)
            Triple(-2300f, -1200f, 0), Triple(-2900f, 600f, 1), Triple(-3600f, -2400f, 0),
            Triple(-2100f, 2100f, 2), Triple(-4200f, -400f, 0), Triple(-3100f, -4100f, 1),
            Triple(-5800f, 1200f, 0), Triple(-6400f, 3400f, 1), Triple(-4900f, 4100f, 2),
            Triple(-2600f, 4200f, 0), Triple(-1950f, -3400f, 2), Triple(-5100f, -1800f, 1),
            // Lago Esmeralda (visible junto al aeródromo SSLE)
            Triple(-13450f, -16350f, 2), Triple(-13850f, -16800f, 0),
            Triple(-13100f, -16600f, 1), Triple(-13700f, -15900f, 2)
        )
        for ((idx, cz) in coastalZones.withIndex()) {
            s += 23
            val (bx, bz, kind) = cz
            val depth = WorldTerrainSampler.getHeight(bx, bz)
            val useX = if (depth < WorldTerrainSampler.SEA_LEVEL - 0.5f) bx else bx - 900f
            val useZ = bz
            val yaw = hash(s) * PI.toFloat() * 2f
            val lenM = when (kind) {
                0 -> 150f + hash(s + 1) * 85f // Carguero 150–235 m
                1 -> 160f + hash(s + 1) * 60f // Petrolero 160–220 m
                else -> 85f + hash(s + 1) * 40f // Ferry costero
            }
            val spd = 0.45f + hash(s + 2) * 0.65f
            val spec = ShipSpec(useX, useZ, yaw, lenM, spd, kind)
            shipList.add(spec)
            val scale = lenM / 180f
            if (kind == 0) {
                push(csP, csR, useX, WorldTerrainSampler.SEA_LEVEL + 0.4f, useZ, scale, yaw, spd, 1f, (idx * 0.17f) % 1f)
            } else {
                push(tsP, tsR, useX, WorldTerrainSampler.SEA_LEVEL + 0.4f, useZ, scale, yaw, spd, 1f, (idx * 0.23f) % 1f)
            }
            push(wkP, wkR, useX, WorldTerrainSampler.SEA_LEVEL + 0.22f, useZ, scale, yaw, spd, 1f, (idx * 0.17f) % 1f)
        }
        ships = shipList

        housePos = hP.toFloatArray(); houseRot = hR.toFloatArray()
        midRisePos = mP.toFloatArray(); midRiseRot = mR.toFloatArray()
        skyscraperAPos = saP.toFloatArray(); skyscraperARot = saR.toFloatArray()
        skyscraperBPos = sbP.toFloatArray(); skyscraperBRot = sbR.toFloatArray()
        roadPos = rdP.toFloatArray(); roadRot = rdR.toFloatArray()
        carPos = cP.toFloatArray(); carRot = cR.toFloatArray()
        solarPos = solP.toFloatArray(); solarRot = solR.toFloatArray()
        windTowerPos = wtP.toFloatArray(); windTowerRot = wtR.toFloatArray()
        windBladePos = wbP.toFloatArray(); windBladeRot = wbR.toFloatArray()
        coolingTowerPos = ctP.toFloatArray(); coolingTowerRot = ctR.toFloatArray()
        reactorDomePos = dmP.toFloatArray(); reactorDomeRot = dmR.toFloatArray()
        steamPlumePos = stmP.toFloatArray(); steamPlumeRot = stmR.toFloatArray()
        dockPos = dkP.toFloatArray(); dockRot = dkR.toFloatArray()
        cargoShipPos = csP.toFloatArray(); cargoShipRot = csR.toFloatArray()
        tankerShipPos = tsP.toFloatArray(); tankerShipRot = tsR.toFloatArray()
        wakePos = wkP.toFloatArray(); wakeRot = wkR.toFloatArray()

        totalBuildings = (housePos.size + midRisePos.size + skyscraperAPos.size + skyscraperBPos.size) / 4
        totalCars = carPos.size / 4
        totalSolarPanels = solarPos.size / 4
        totalWindTurbines = windTowerPos.size / 4
        totalShips = ships.size
        totalInstances = totalBuildings + totalRoadSegments + totalCars + totalSolarPanels +
            totalWindTurbines + (coolingTowerPos.size / 4) + (reactorDomePos.size / 4) +
            (dockPos.size / 4) + totalShips
    }

    /** Grafo MST (Prim) + algunas aristas cortas adicionales para red vial realista. */
    private fun buildMstPlusExtras(nodes: List<Pair<Float, Float>>): List<Pair<Int, Int>> {
        val n = nodes.size
        if (n <= 1) return emptyList()
        val inTree = BooleanArray(n)
        val bestDist = FloatArray(n) { Float.MAX_VALUE }
        val parent = IntArray(n) { -1 }
        bestDist[0] = 0f

        val edges = ArrayList<Pair<Int, Int>>(n + 8)
        for (step in 0 until n) {
            var u = -1
            var minD = Float.MAX_VALUE
            for (i in 0 until n) {
                if (!inTree[i] && bestDist[i] < minD) {
                    minD = bestDist[i]
                    u = i
                }
            }
            if (u == -1) break
            inTree[u] = true
            if (parent[u] != -1) edges.add(parent[u] to u)
            for (v in 0 until n) {
                if (!inTree[v]) {
                    val d = hypot(nodes[u].first - nodes[v].first, nodes[u].second - nodes[v].second)
                    if (d < bestDist[v]) {
                        bestDist[v] = d
                        parent[v] = u
                    }
                }
            }
        }
        // Añadir aristas extra entre nodos cercanos (anillos viales entre ciudades y aeródromos)
        val seen = HashSet<Int>(edges.size * 2)
        for ((a, b) in edges) seen.add(minOf(a, b) * 1000 + maxOf(a, b))
        var extras = 0
        for (i in 0 until minOf(12, n)) {
            val (ix, iz) = nodes[i]
            val nearest = (0 until n)
                .filter { it != i }
                .sortedBy { hypot(ix - nodes[it].first, iz - nodes[it].second) }
                .take(3)
            for (j in nearest) {
                val key = minOf(i, j) * 1000 + maxOf(i, j)
                if (seen.add(key)) {
                    edges.add(i to j)
                    extras++
                    if (extras >= 10) return edges
                }
            }
        }
        return edges
    }
}
