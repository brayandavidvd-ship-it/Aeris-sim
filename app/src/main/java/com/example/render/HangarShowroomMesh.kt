package com.example.render

/**
 * Interior 3D procedural de Hangar cerrado tipo showroom para el Paso 2 de menú.
 * Diseñado dentro de [-29..+29] x [0..17.5] x [-30..+30] m con lámina acanalada
 * procedural, portón corredizo retraído (42 x 13.5 m) enmarcando pista/cielo vivos,
 * franjas diagonales de fosa, banco de trabajo, caja roja mate, tambores,
 * carro remolcador/combustible, 8 conos y escalera móvil.
 * Separación vertical estricta para 0 z-fighting (conjunto elevado +1.20 m sobre terreno exterior):
 *   concreto = 0.000f · plataforma = 0.040f · anillo y marcas = 0.065f · sombra = 0.085f
 */
class HangarShowroomModel(
    val concreteFloor: SimpleMesh,
    val floorMarkings: SimpleMesh,
    val pitBlackStripes: SimpleMesh,
    val wallsAndDoor: SimpleMesh,
    val steelTrusses: SimpleMesh,
    val lampFixtures: SimpleMesh,
    val lampBulbs: SimpleMesh,
    val lampCones: SimpleMesh,
    val propsBody: SimpleMesh,
    val propsAccent: SimpleMesh,
    val propsRed: SimpleMesh,
    val extraPropsTriangles: Int,
    val totalTriangles: Int
)

object HangarShowroomFactory {

    val lampPositions = listOf(
        floatArrayOf(-11f, 15.2f, -12f),
        floatArrayOf(0f, 15.2f, -12f),
        floatArrayOf(11f, 15.2f, -12f),
        floatArrayOf(-11f, 15.2f, 8f),
        floatArrayOf(0f, 15.2f, 8f),
        floatArrayOf(11f, 15.2f, 8f)
    )

    const val HANGAR_ELEVATION_OFFSET_M = 1.20f
    const val FLOOR_Y = 0.000f
    const val PLATFORM_TOP_Y = 0.040f
    const val MARKINGS_Y = 0.065f
    const val SHADOW_BLOB_Y = 0.085f

    fun createHangarShowroom(): HangarShowroomModel {
        val floorBuilder = MeshBuilder().apply {
            // Losa de concreto amplia en y = 0.000f (juntas y micrograno vía shader uMaterialKind=4)
            addQuad(
                -29.5f, FLOOR_Y, 30.5f,
                29.5f, FLOOR_Y, 30.5f,
                29.5f, FLOOR_Y, -31.0f,
                -29.5f, FLOOR_Y, -31.0f
            )
        }.build()

        val markingsBuilder = MeshBuilder().apply {
            val y = MARKINGS_Y
            // Líneas laterales de zona segura
            for (side in floatArrayOf(-1f, 1f)) {
                val x = side * 15.2f
                addQuad(x - 0.18f, y, 22f, x + 0.18f, y, 22f, x + 0.18f, y, -27f, x - 0.18f, y, -27f)
            }
            // Eje de remolque hacia salida abierta (-Z)
            for (i in -3..1) {
                val z0 = -15.5f - i * 3.8f
                val z1 = z0 - 2.2f
                addQuad(-0.14f, y, z0, 0.14f, y, z0, 0.14f, y, z1, -0.14f, y, z1)
            }
            // Franjas diagonales amarillas de fosa frente al portón y los laterales
            for (i in -7..6) {
                val x0 = i * 2.8f
                addQuad(x0, y, -28.0f, x0 + 1.15f, y, -28.0f, x0 + 1.75f, y, -29.4f, x0 + 0.60f, y, -29.4f)
            }
            // Señalización diagonal junto a los bancos laterales
            for (side in floatArrayOf(-1f, 1f)) {
                val bx = side * 20.6f
                for (i in -2..4) {
                    val z0 = i * 3.0f
                    addQuad(bx - 0.7f, y, z0, bx + 0.7f, y, z0 + 0.4f, bx + 0.7f, y, z0 + 1.4f, bx - 0.7f, y, z0 + 1.0f)
                }
            }
        }.build()

        val pitBlackBuilder = MeshBuilder().apply {
            val y = MARKINGS_Y
            for (i in -7..6) {
                val x0 = i * 2.8f + 1.40f
                addQuad(x0, y, -28.0f, x0 + 1.15f, y, -28.0f, x0 + 1.75f, y, -29.4f, x0 + 0.60f, y, -29.4f)
            }
            for (side in floatArrayOf(-1f, 1f)) {
                val bx = side * 20.6f
                for (i in -2..4) {
                    val z0 = i * 3.0f + 1.5f
                    addQuad(bx - 0.7f, y, z0, bx + 0.7f, y, z0 + 0.4f, bx + 0.7f, y, z0 + 1.4f, bx - 0.7f, y, z0 + 1.0f)
                }
            }
        }.build()

        val wallsBuilder = MeshBuilder().apply {
            val w = 29.0f
            val zBack = 30.0f
            val zFront = -30.0f
            val hWall = 16.0f
            val hRoof = 17.8f

            // Pared trasera (+Z) cerrada con hastial triangular (CCW vista desde el interior -> normal -Z)
            addQuad(w, 0f, zBack, -w, 0f, zBack, -w, hWall, zBack, w, hWall, zBack)
            addTri(w, hWall, zBack, -w, hWall, zBack, 0f, hRoof, zBack)
            // Zócalo reforzado en pared trasera
            addBox(0f, 1.3f, zBack - 0.25f, w * 1.98f, 2.6f, 0.4f)

            // Paredes laterales cerradas (CCW vistas desde el interior: X = -w normal +X, X = +w normal -X)
            addQuad(-w, 0f, zBack, -w, 0f, zFront, -w, hWall, zFront, -w, hWall, zBack)
            addQuad(w, 0f, zFront, w, 0f, zBack, w, hWall, zBack, w, hWall, zFront)
            // Zócalos laterales
            addBox(-w + 0.22f, 1.25f, 0f, 0.38f, 2.5f, 59.4f)
            addBox(w - 0.22f, 1.25f, 0f, 0.38f, 2.5f, 59.4f)

            // Costillas / pilares estructurales H laterales (5 por lado)
            for (i in 0..4) {
                val z = -22f + i * 11.5f
                addBox(-w + 0.40f, hWall * 0.5f, z, 0.72f, hWall, 0.65f)
                addBox(w - 0.40f, hWall * 0.5f, z, 0.72f, hWall, 0.65f)
            }

            // Techo a dos aguas cerrado (CCW visto desde el interior -> normales apuntando hacia adentro/abajo)
            addQuad(-w, hWall, zBack, -w, hWall, zFront, 0f, hRoof, zFront, 0f, hRoof, zBack)
            addQuad(0f, hRoof, zBack, 0f, hRoof, zFront, w, hWall, zFront, w, hWall, zBack)

            // Fachada frontal (Z = -30) con hastial cerrado y gran portón abierto (42 x 13.5 m)
            val doorHalfW = 21.0f
            val doorH = 13.5f
            addBox(-(w + doorHalfW) * 0.5f, hWall * 0.5f, zFront, w - doorHalfW, hWall, 0.6f)
            addBox((w + doorHalfW) * 0.5f, hWall * 0.5f, zFront, w - doorHalfW, hWall, 0.6f)
            addBox(0f, (hWall + doorH) * 0.5f, zFront, doorHalfW * 2.0f, hWall - doorH, 0.75f)
            // Hastial frontal cerrado (CCW visto desde el interior -> normal +Z)
            addTri(-w, hWall, zFront, w, hWall, zFront, 0f, hRoof, zFront)
            // Hojas correderas retraídas en ambos extremos del vano
            addBox(-doorHalfW - 0.9f, doorH * 0.5f, zFront + 0.62f, 1.8f, doorH, 0.55f)
            addBox(-doorHalfW - 2.9f, doorH * 0.5f, zFront + 1.05f, 1.8f, doorH, 0.55f)
            addBox(doorHalfW + 0.9f, doorH * 0.5f, zFront + 0.62f, 1.8f, doorH, 0.55f)
            addBox(doorHalfW + 2.9f, doorH * 0.5f, zFront + 1.05f, 1.8f, doorH, 0.55f)
        }.build()

        val trussBuilder = MeshBuilder().apply {
            val w = 28.6f
            val hBottom = 15.1f
            val hTop = 17.5f
            // 5 cerchas metálicas de techo
            for (i in 0..4) {
                val z = -22f + i * 11.5f
                addBox(0f, hBottom, z, w * 2f, 0.36f, 0.32f)
                // Diagonal izquierda y derecha
                addBox(-w * 0.5f, (hBottom + hTop) * 0.5f, z, w * 0.96f, 0.24f, 0.26f)
                addBox(w * 0.5f, (hBottom + hTop) * 0.5f, z, w * 0.96f, 0.24f, 0.26f)
                // Montantes verticales internos
                for (mx in floatArrayOf(-18f, -9f, 0f, 9f, 18f)) {
                    val colH = hTop - hBottom - kotlin.math.abs(mx) * ((hTop - hBottom) / w)
                    if (colH > 0.3f) {
                        addBox(mx, hBottom + colH * 0.5f, z, 0.24f, colH, 0.24f)
                    }
                }
            }
            // Correas longitudinales + riel superior del portón
            for (lx in floatArrayOf(-18f, -9f, 0f, 9f, 18f)) {
                addBox(lx, 15.38f, 0f, 0.22f, 0.22f, 58f)
            }
            addBox(0f, 13.72f, -29.35f, 56f, 0.32f, 0.48f)
        }.build()

        val lampFixturesBuilder = MeshBuilder().apply {
            for (lp in lampPositions) {
                val x = lp[0]; val y = lp[1]; val z = lp[2]
                addBox(x, y + 0.65f, z, 0.10f, 1.2f, 0.10f)
                addBox(x, y, z, 1.75f, 0.30f, 0.80f)
            }
        }.build()

        val lampBulbsBuilder = MeshBuilder().apply {
            for (lp in lampPositions) {
                addBox(lp[0], lp[1] - 0.16f, lp[2], 1.44f, 0.10f, 0.54f)
            }
        }.build()

        val coneBuilder = MeshBuilder().apply {
            addCylinderY(-11.0f, 0.0f, 4.6f, 0.55f, segments = 16)
        }.build()

        // Utilería metálica/gris agrupada en 1 draw call
        val propsBodyBuilder = MeshBuilder().apply {
            // Banco de trabajo largo izquierdo + repisa superior + patas
            addBox(-24.2f, 0.96f, 8.5f, 1.55f, 0.10f, 6.8f)
            addBox(-24.2f, 0.46f, 5.4f, 1.35f, 0.90f, 0.22f)
            addBox(-24.2f, 0.46f, 11.6f, 1.35f, 0.90f, 0.22f)
            addBox(-24.2f, 0.32f, 8.5f, 1.25f, 0.08f, 6.0f)
            // Gabinete de herramientas alto izquierdo
            addBox(-24.3f, 1.10f, -3.5f, 1.35f, 2.20f, 3.8f)
            // Banco de trabajo derecho
            addBox(24.2f, 0.96f, 11.5f, 1.50f, 0.10f, 5.6f)
            addBox(24.2f, 0.46f, 8.9f, 1.30f, 0.90f, 0.22f)
            addBox(24.2f, 0.46f, 14.1f, 1.30f, 0.90f, 0.22f)
            // Carrito remolcador / GPU derecha trasera + ruedas
            addBox(18.6f, 0.68f, 17.5f, 1.45f, 0.98f, 2.55f)
            addBox(18.6f, 0.25f, 15.8f, 0.16f, 0.12f, 1.15f)
            for (wx in floatArrayOf(-0.68f, 0.68f)) {
                for (wz in floatArrayOf(-0.85f, 0.85f)) {
                    addBox(18.6f + wx, 0.22f, 17.5f + wz, 0.22f, 0.44f, 0.44f)
                }
            }
            // Tambores de combustible metálicos (3 izquierda + 2 derecha)
            for (d in 0 until 3) {
                val dz = 16.5f + d * 1.15f
                addBox(-24.2f, 0.56f, dz, 0.72f, 1.12f, 0.72f)
            }
            // Escalera móvil de servicio derecha
            for (step in 0..5) {
                addBox(17.8f, 0.38f + step * 0.40f, -8.5f + step * 0.30f, 1.05f, 0.08f, 0.32f)
            }
            addBox(17.8f, 2.60f, -6.7f, 1.12f, 0.10f, 1.10f)
            addBox(17.25f, 1.35f, -7.7f, 0.10f, 2.70f, 0.12f)
            addBox(18.35f, 1.35f, -7.7f, 0.10f, 2.70f, 0.12f)
            addBox(17.25f, 1.35f, -6.2f, 0.10f, 2.70f, 0.12f)
            addBox(18.35f, 1.35f, -6.2f, 0.10f, 2.70f, 0.12f)
        }.build()

        // Acentos amarillos industriales (tapa carro GPU + 8 conos de seguridad)
        val propsAccentBuilder = MeshBuilder().apply {
            addBox(18.6f, 1.24f, 17.5f, 1.38f, 0.16f, 2.45f)
            addBox(-24.2f, 1.08f, 15.3f, 0.74f, 0.08f, 0.74f)
            // 8 conos de seguridad distribuidos cerca del umbral y laterales
            val coneCoords = arrayOf(
                -15.6f to -24.5f, -15.6f to -16.5f, -15.6f to -8.0f, -15.6f to 16.0f,
                15.6f to -24.5f, 15.6f to -16.5f, 15.6f to -8.0f, 15.6f to 16.0f
            )
            for ((cx, cz) in coneCoords) {
                addBox(cx, 0.04f, cz, 0.56f, 0.08f, 0.56f)
                addConeAt(cx, 0.08f, cz, 0.82f, 0.24f, 8)
            }
        }.build()

        // Elementos rojo mate (caja de herramientas con cajones + extintores + tambores)
        val propsRedBuilder = MeshBuilder().apply {
            // Caja de herramientas rodante rojo mate (izquierda trasera)
            addBox(-18.2f, 0.72f, 16.4f, 1.20f, 1.28f, 2.05f)
            addBox(-18.2f, 1.44f, 16.4f, 1.12f, 0.36f, 1.88f)
            // Tambores rojos de aceite
            addBox(24.0f, 0.56f, 17.2f, 0.72f, 1.12f, 0.72f)
            addBox(24.0f, 0.56f, 18.4f, 0.72f, 1.12f, 0.72f)
            // Extintores junto a columnas
            for (z in floatArrayOf(-10.5f, 12.5f)) {
                addBox(-27.8f, 0.55f, z, 0.34f, 1.05f, 0.34f)
                addBox(27.8f, 0.55f, z, 0.34f, 1.05f, 0.34f)
            }
        }.build()

        val extraPropsVerts = wallsBuilder.vertexCount +
            trussBuilder.vertexCount +
            propsBodyBuilder.vertexCount +
            propsAccentBuilder.vertexCount +
            propsRedBuilder.vertexCount

        val totalVerts = floorBuilder.vertexCount +
            markingsBuilder.vertexCount +
            pitBlackBuilder.vertexCount +
            extraPropsVerts +
            lampFixturesBuilder.vertexCount +
            lampBulbsBuilder.vertexCount +
            coneBuilder.vertexCount * lampPositions.size

        return HangarShowroomModel(
            concreteFloor = floorBuilder,
            floorMarkings = markingsBuilder,
            pitBlackStripes = pitBlackBuilder,
            wallsAndDoor = wallsBuilder,
            steelTrusses = trussBuilder,
            lampFixtures = lampFixturesBuilder,
            lampBulbs = lampBulbsBuilder,
            lampCones = coneBuilder,
            propsBody = propsBodyBuilder,
            propsAccent = propsAccentBuilder,
            propsRed = propsRedBuilder,
            extraPropsTriangles = extraPropsVerts / 3,
            totalTriangles = totalVerts / 3
        )
    }

    private fun MeshBuilder.addConeAt(
        cx: Float, baseY: Float, cz: Float,
        tipY: Float, radius: Float, segments: Int
    ) {
        val step = (kotlin.math.PI * 2.0 / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            addTri(
                cx + kotlin.math.cos(a0) * radius, baseY, cz + kotlin.math.sin(a0) * radius,
                cx, tipY, cz,
                cx + kotlin.math.cos(a1) * radius, baseY, cz + kotlin.math.sin(a1) * radius
            )
        }
    }
}
