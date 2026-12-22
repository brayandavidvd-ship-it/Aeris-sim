package com.example.render

/**
 * Interior 3D completo de 360° para la vista de cabina (CameraMode.COCKPIT).
 * Agrupado por material para minimizar cambios de estado GLES30 y mantener
 * un presupuesto estricto muy por debajo de 15,000 triángulos.
 *
 * Incluye:
 * - Techo con consola superior (overhead) y bloques de interruptores:
 *   MASTER, BAT, ALT, FUEL PUMP, AVIONICS, NAV, STROBE, LAND, BCN.
 * - Salidas de aire (vents), auricular colgado, pilares A y B, puertas y marcos.
 * - Ventanas laterales tintadas ligeramente con gradiente de cielo.
 * - Asiento de copiloto, respaldos traseros, piso y consola central.
 * - Visera antirreflejo (glareshield) alrededor del panel de instrumentos.
 * - Mandos animados separados: volante (yoke), palanca de gases, flaps, rueda de trim, tren.
 * - Manija estática visual de timón de agua exclusiva del hidroavión C-206.
 */
class CockpitInteriorModel(
    val darkPlastic: SimpleMesh,
    val hullPaint: SimpleMesh,
    val metal: SimpleMesh,
    val fabric: SimpleMesh,
    val glassTint: SimpleMesh,
    val headset: SimpleMesh,
    val overheadSwitches: SimpleMesh,
    val yokeWheel: SimpleMesh,
    val throttleLever: SimpleMesh,
    val flapsLever: SimpleMesh,
    val trimWheel: SimpleMesh,
    val gearLever: SimpleMesh,
    val waterRudderStatic: SimpleMesh,
    val rudderPedal: SimpleMesh,
    val totalTriangles: Int
)

object CockpitInteriorFactory {

    /**
     * Genera la cabina en coordenadas locales relativas al ojo del piloto (0, 0, 0),
     * mirando hacia -Z (morro del avión).
     * El panel de instrumentos se coloca en (0.18, -0.31, -0.78) inclinado -14° hacia arriba.
     * Incluye mamparo inferior cerrado (firewall/kickpanel) hasta y <= -0.92f y pozo de pedales.
     */
    fun createCockpitInterior(): CockpitInteriorModel {
        val darkPlastic = MeshBuilder().apply {
            // Visera antirreflejo (glareshield) baja sobre el panel, por debajo del horizonte del piloto
            addBox(0.18f, -0.04f, -0.94f, 1.82f, 0.04f, 0.36f)
            addBox(0.18f, -0.035f, -0.75f, 1.78f, 0.024f, 0.07f)
            // Cuerpo principal del tablero DETRÁS del quad panelVao (-0.78 inclinado -14° => Z más profundo -0.845)
            addBox(0.18f, -0.36f, -0.97f, 1.80f, 0.64f, 0.14f)
            // Mamparo inferior cerrado (firewall / kickpanel) que conecta borde inferior del tablero (y=-0.68) con piso (y=-0.92 <= floorY)
            addBox(0.18f, -0.74f, -1.03f, 1.92f, 0.44f, 0.14f)
            // Panel inclinado bajo el tablero mirando hacia el ojo del piloto (orden CCW)
            addQuad(
                -0.78f, -0.92f, -1.06f,
                1.14f, -0.92f, -1.06f,
                1.14f, -0.58f, -0.86f,
                -0.78f, -0.58f, -0.86f
            )
            // Cierre frontal del pozo de pedales y sello inferior con el piso
            addQuad(
                -0.78f, -0.92f, -0.50f,
                1.14f, -0.92f, -0.50f,
                1.14f, -0.92f, -1.10f,
                -0.78f, -0.92f, -1.10f
            )
            // Paredes laterales del pozo de pedales (sellando izquierda y derecha mirando hacia dentro)
            addQuad(
                -0.72f, -0.92f, -1.08f,
                -0.72f, -0.92f, -0.50f,
                -0.72f, -0.02f, -0.50f,
                -0.72f, -0.02f, -1.08f
            )
            addQuad(
                1.08f, -0.92f, -0.50f,
                1.08f, -0.92f, -1.08f,
                1.08f, -0.02f, -1.08f,
                1.08f, -0.02f, -0.50f
            )
            // Rebordes laterales del tablero
            addBox(-0.70f, -0.34f, -0.68f, 0.14f, 0.88f, 0.72f)
            addBox(1.06f, -0.34f, -0.68f, 0.14f, 0.88f, 0.72f)
            // Consola central / pedestal y flancos inferiores cerrados hasta y=-0.92f
            addBox(0.24f, -0.62f, -0.42f, 0.30f, 0.42f, 0.86f)
            addBox(0.24f, -0.78f, -0.52f, 0.30f, 0.28f, 1.04f)
            addBox(0.24f, -0.74f, 0.22f, 0.26f, 0.28f, 0.90f)
            // Columna del mando (yoke)
            addTaperedCylinderZ(-0.82f, 0.042f, 0.042f, -0.36f, -0.52f, 0.036f, 0.036f, -0.36f, 10)
            // Salidas de aire superiores
            addTaperedCylinderZ(-0.80f, 0.045f, 0.045f, -0.06f, -0.74f, 0.040f, 0.040f, -0.06f, 10, xOff = -0.52f)
            addTaperedCylinderZ(-0.80f, 0.045f, 0.045f, -0.06f, -0.74f, 0.040f, 0.040f, -0.06f, 10, xOff = 0.86f)
        }.build()

        val hullPaint = MeshBuilder().apply {
            // Piso completo extendido hacia delante bajo el mamparo (sin grietas)
            addBox(0.18f, -0.90f, 0.04f, 1.96f, 0.08f, 2.38f)
            // Placa frontal superior del firewall tras el parabrisas inferior
            addBox(0.18f, -0.64f, -1.08f, 1.96f, 0.68f, 0.08f)
            // Paneles inferiores de puertas laterales (izq y der)
            addBox(-0.74f, -0.48f, -0.04f, 0.08f, 0.82f, 1.96f)
            addBox(1.10f, -0.48f, -0.04f, 0.08f, 0.82f, 1.96f)
            // Mamparo trasero de la cabina (vista 360° completa)
            addBox(0.18f, -0.10f, 1.16f, 1.92f, 1.56f, 0.12f)
            // Techo curvo por segmentos
            addBox(0.18f, 0.60f, -0.08f, 1.66f, 0.08f, 1.24f)
            addQuad(-0.74f, 0.50f, -0.70f, -0.64f, 0.62f, -0.70f, -0.64f, 0.62f, 1.12f, -0.74f, 0.50f, 1.12f)
            addQuad(1.00f, 0.62f, -0.70f, 1.10f, 0.50f, -0.70f, 1.10f, 0.50f, 1.12f, 1.00f, 0.62f, 1.12f)
            addBox(0.18f, 0.62f, 0.80f, 1.84f, 0.08f, 0.72f)
            // Pilares A inclinados (izq / der)
            addQuad(-0.74f, -0.02f, -0.76f, -0.64f, -0.02f, -0.76f, -0.58f, 0.56f, -0.42f, -0.70f, 0.56f, -0.42f)
            addQuad(1.00f, -0.02f, -0.76f, 1.10f, -0.02f, -0.76f, 1.06f, 0.56f, -0.42f, 0.94f, 0.56f, -0.42f)
            addBox(-0.69f, 0.28f, -0.58f, 0.07f, 0.66f, 0.08f)
            addBox(1.05f, 0.28f, -0.58f, 0.07f, 0.66f, 0.08f)
            // Pilares B verticales tras las puertas
            addBox(-0.72f, 0.14f, 0.34f, 0.09f, 1.02f, 0.14f)
            addBox(1.08f, 0.14f, 0.34f, 0.09f, 1.02f, 0.14f)
            // Esquinas traseras
            addBox(-0.72f, 0.14f, 1.10f, 0.10f, 1.02f, 0.14f)
            addBox(1.08f, 0.14f, 1.10f, 0.10f, 1.02f, 0.14f)
        }.build()

        val metal = MeshBuilder().apply {
            // Consola superior (overhead panel)
            addBox(0.18f, 0.53f, -0.26f, 0.78f, 0.06f, 0.36f)
            // Rieles de los asientos en el piso
            addBox(-0.18f, -0.85f, 0.18f, 0.04f, 0.03f, 1.30f)
            addBox(0.16f, -0.85f, 0.18f, 0.04f, 0.03f, 1.30f)
            addBox(0.42f, -0.85f, 0.18f, 0.04f, 0.03f, 1.30f)
            addBox(0.76f, -0.85f, 0.18f, 0.04f, 0.03f, 1.30f)
            // Barra transversal del soporte de pedales de timón
            addBox(-0.02f, -0.78f, -0.94f, 0.42f, 0.024f, 0.024f)
            // Marcos cromados de salidas de aire y cuadrante de gases
            addBox(0.24f, -0.42f, -0.60f, 0.22f, 0.04f, 0.24f)
            // Gancho de auriculares en pilar lateral derecho
            addBox(0.98f, 0.36f, -0.48f, 0.06f, 0.03f, 0.04f)
            // Manillas metálicas de puertas
            addBox(-0.68f, -0.28f, -0.14f, 0.04f, 0.05f, 0.16f)
            addBox(1.04f, -0.28f, -0.14f, 0.04f, 0.05f, 0.16f)
            // Biseles inferiores de puertas y consola de flaps/trim
            addBox(0.24f, -0.46f, -0.28f, 0.26f, 0.04f, 0.30f)
        }.build()

        val overheadSwitches = MeshBuilder().apply {
            // 9 interruptores físicos en consola superior:
            // MASTER, BAT, ALT, FUEL PUMP, AVIONICS, NAV, STROBE, LAND, BCN
            val xs = floatArrayOf(-0.12f, -0.04f, 0.04f, 0.12f, 0.20f, 0.28f, 0.36f, 0.44f, 0.52f)
            for (i in xs.indices) {
                val z = if (i < 5) -0.32f else -0.20f
                addBox(xs[i], 0.49f, z, 0.035f, 0.045f, 0.028f)
            }
        }.build()

        val fabric = MeshBuilder().apply {
            // Asiento de copiloto (visible al mirar a la derecha)
            addBox(0.60f, -0.62f, 0.02f, 0.48f, 0.14f, 0.48f)
            addBox(0.60f, -0.24f, 0.26f, 0.46f, 0.68f, 0.12f)
            addBox(0.60f, 0.16f, 0.27f, 0.24f, 0.20f, 0.10f)
            // Asiento de piloto (respaldo y cojín debajo del ojo)
            addBox(0.0f, -0.62f, 0.02f, 0.48f, 0.14f, 0.48f)
            addBox(0.0f, -0.24f, 0.28f, 0.44f, 0.62f, 0.12f)
            // Respaldos traseros (visibles al girar 180°)
            addBox(-0.16f, -0.34f, 0.90f, 0.54f, 0.58f, 0.14f)
            addBox(0.56f, -0.34f, 0.90f, 0.54f, 0.58f, 0.14f)
            addBox(0.20f, -0.64f, 0.72f, 1.38f, 0.14f, 0.44f)
            // Reposabrazos laterales
            addBox(-0.66f, -0.36f, 0.04f, 0.08f, 0.06f, 0.52f)
            addBox(1.02f, -0.36f, 0.04f, 0.08f, 0.06f, 0.52f)
        }.build()

        val glassTint = MeshBuilder().apply {
            // Ventanas laterales y cuartos traseros
            addQuad(-0.72f, -0.11f, -0.66f, -0.72f, -0.11f, 0.30f, -0.66f, 0.52f, 0.30f, -0.66f, 0.52f, -0.44f)
            addQuad(1.08f, -0.11f, 0.30f, 1.08f, -0.11f, -0.66f, 1.02f, 0.52f, -0.44f, 1.02f, 0.52f, 0.30f)
            addQuad(-0.72f, -0.11f, 0.40f, -0.72f, -0.11f, 1.06f, -0.66f, 0.52f, 1.06f, -0.66f, 0.52f, 0.40f)
            addQuad(1.08f, -0.11f, 1.06f, 1.08f, -0.11f, 0.40f, 1.02f, 0.52f, 0.40f, 1.02f, 0.52f, 1.06f)
        }.build()

        val headset = MeshBuilder().apply {
            // Diadema y copas del auricular colgado en el lado derecho
            addBox(0.95f, 0.30f, -0.46f, 0.04f, 0.14f, 0.03f)
            addTaperedCylinderZ(-0.49f, 0.055f, 0.065f, 0.22f, -0.44f, 0.055f, 0.065f, 0.22f, 10, xOff = 0.92f)
            addTaperedCylinderZ(-0.49f, 0.055f, 0.065f, 0.22f, -0.44f, 0.055f, 0.065f, 0.22f, 10, xOff = 0.99f)
        }.build()

        // ─── CONTROLES ANIMADOS SEPARADOS ───
        val yokeWheel = MeshBuilder().apply {
            // Volante (yoke) estilo cuerno ergonómico centrado en (0, 0, 0)
            addBox(0f, -0.05f, 0f, 0.28f, 0.045f, 0.035f)
            addBox(-0.14f, 0.02f, 0f, 0.042f, 0.17f, 0.038f)
            addBox(0.14f, 0.02f, 0f, 0.042f, 0.17f, 0.038f)
            addBox(-0.11f, 0.09f, 0f, 0.06f, 0.035f, 0.035f)
            addBox(0.11f, 0.09f, 0f, 0.06f, 0.035f, 0.035f)
            // Cubo central
            addTaperedCylinderZ(-0.025f, 0.048f, 0.038f, -0.05f, 0.025f, 0.048f, 0.038f, -0.05f, 10)
        }.build()

        val throttleLever = MeshBuilder().apply {
            addBox(0f, 0.06f, 0f, 0.018f, 0.13f, 0.018f)
            addBox(0f, 0.13f, 0f, 0.052f, 0.036f, 0.044f)
        }.build()

        val flapsLever = MeshBuilder().apply {
            addBox(0f, 0.055f, 0f, 0.016f, 0.12f, 0.016f)
            addBox(0f, 0.115f, 0f, 0.042f, 0.026f, 0.038f)
        }.build()

        val trimWheel = MeshBuilder().apply {
            // Rueda de compensador (trim) en consola central
            addTaperedCylinderZ(-0.06f, 0.075f, 0.075f, 0f, 0.06f, 0.075f, 0.075f, 0f, 14)
        }.build()

        val gearLever = MeshBuilder().apply {
            addBox(0f, 0.065f, 0f, 0.018f, 0.14f, 0.018f)
            addBox(0f, 0.135f, 0f, 0.044f, 0.044f, 0.044f)
        }.build()

        val waterRudderStatic = MeshBuilder().apply {
            // Manija T estática visual exclusiva del hidroavión C-206
            addBox(0f, 0.06f, 0f, 0.016f, 0.13f, 0.016f)
            addBox(0f, 0.128f, 0f, 0.095f, 0.022f, 0.026f)
        }.build()

        // Pedal de timón sencillo (se renderiza 2 veces: izq/der desplazados por yaw)
        val rudderPedal = MeshBuilder().apply {
            addBox(0f, 0.06f, -0.02f, 0.018f, 0.13f, 0.018f)
            addBox(0f, 0.10f, 0.01f, 0.085f, 0.115f, 0.020f)
            addBox(0f, 0.15f, 0.018f, 0.090f, 0.016f, 0.022f)
        }.build()

        val allMeshes = listOf(
            darkPlastic, hullPaint, metal, fabric, glassTint, headset,
            overheadSwitches, yokeWheel, throttleLever, flapsLever,
            trimWheel, gearLever, waterRudderStatic, rudderPedal
        )
        // Incluye la segunda instancia visual del pedal derecho
        val totalTris = allMeshes.sumOf { it.vertexCount / 3 } + (rudderPedal.vertexCount / 3)

        return CockpitInteriorModel(
            darkPlastic = darkPlastic,
            hullPaint = hullPaint,
            metal = metal,
            fabric = fabric,
            glassTint = glassTint,
            headset = headset,
            overheadSwitches = overheadSwitches,
            yokeWheel = yokeWheel,
            throttleLever = throttleLever,
            flapsLever = flapsLever,
            trimWheel = trimWheel,
            gearLever = gearLever,
            waterRudderStatic = waterRudderStatic,
            rudderPedal = rudderPedal,
            totalTriangles = totalTris
        )
    }
}
