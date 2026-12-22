# Aeris Sim 2.0 — Exploración Amplia, Vuelo Asistido y Modo Combate

Actualización mayor de Aeris Sim que transforma la experiencia hacia vuelos largos y accesibles en Sistema Internacional, un mundo costero-alpino-árido de 4 aeródromos con puntos de referencia vivos, 6 aeronaves procedurales con mejoras persistentes y un modo de Combate independiente para los cazas, manteniendo la estética **Material Design 3 mate** y fluidez de 45–60 FPS.

## Decisiones confirmadas y revisión

> [!IMPORTANT]
> Estas preferencias fueron confirmadas y guiarán toda la implementación:

- **Aeródromo de salida**: Selector directo en el menú principal para elegir entre los 4 aeródromos (Costa Sur, Sierra Norte, Lago Esmeralda y Meseta Este).
- **Economía de mejoras**: Inicio con **300 puntos de vuelo** guardados en DataStore, acumulando más al aterrizar suave, explorar aeródromos, pasar aros o acertar blancos en Combate.
- **Ritmo del modo Combate**: **Drones y globos en patrulla** (además de blancos terrestres) con **munición infinita** (cañón automático y misil ligero guiado), exclusivo de los cazas e invisible en exploración.
- **Unidades y física por defecto**: **Sistema Internacional** (km/h, m, m/s, rumbo cardinal) y **Física: Fácil (Asistida)** activos por defecto, con selectores en Ajustes para cambiar a nudos/pies y física Realista.

## 1. Visión general y concepto

- **Qué ofrece**: Un simulador de vuelo nativo en español donde cualquier usuario puede despegar, explorar un archipiélago y cordillera de ~25 km de radio y aterrizar sin frustración gracias al modo asistido, mientras los jugadores avanzados pueden activar físicas realistas, unidades aeronáuticas clásicas o probar puntería en el modo Combate.
- **Público objetivo**: Jugadores móviles que desean explorar paisajes 3D amplios y pilotar distintos tipos de aeronaves con controles táctiles cómodos y estética limpia sin recargar la pantalla.
- **Valor principal**: Mayor claridad visual, despegues y aterrizajes fluidos con un toque, progresión duradera por aeronave y variedad real entre vuelo civil, anfibio, transporte y caza.

## 2. Experiencia de usuario y diseño visual

### Flujos clave
1. **Menú principal (Hangar y ruta)**: El usuario observa su avión en vivo sobre el aeródromo elegido, desliza o toca entre las **6 aeronaves**, selecciona **aeródromo de salida**, modo de juego (**Vuelo libre**, **Desafío aterrizaje**, **Carrera por aros**, **Emergencia**, **Tutorial**, **Combate**), clima y abre la pestaña **Mejoras** para invertir puntos en las 4 categorías de su avión.
2. **Vuelo fácil / exploración**: Al iniciar en pista, aparecen botones compactos y claros de **DESPEGAR** (en tierra) o **ATERRIZAR** (en aproximación a cualquier aeródromo). El HUD muestra únicamente velocidad en **km/h**, altura en **m**, tasa vertical en **m/s**, rumbo cardinal (**N 034°**, **NE 045°**) y distancia en **km** al próximo aeródromo o punto de interés.
3. **Vuelo con hidroavión / anfibio**: Permite aterrizar y despegar tanto en las 4 pistas como sobre el mar o los lagos, con flotación estable y espuma de estela sobre el agua.
4. **Modo Combate independiente**: Al elegir *Combate* (auto-seleccionando un caza si el usuario tenía una aeronave civil), aparecen los controles dedicados de **CAÑÓN** y **MISIL**, indicador de blancos en pantalla con distancia en km y contador de bajas/puntos. En cualquier otro modo las armas desaparecen por completo.
5. **Ajustes avanzados**: Selectores mate para **Física** (*Fácil (Asistida)* / *Realista*), **Unidades** (*Sistema Internacional km/h y m* / *Aeronáutico kt y ft*), calidad gráfica (*Auto* anclado en *Alto* con escala dinámica por frame time), clima, sensibilidad y audio.

### Identidad visual (Material Design 3 mate)
- **Dirección estética**: Aviónica mate de cabina moderna — cero bordes fluorescentes, cero brillos neón y máximo contraste de lectura bajo cielo de mediodía.
- **Paleta de colores**: Base carbón `#141920`, paneles elevados `#1F2731`, acento azul aviación desaturado `#5B8DB8`, contenedor activo `#2A4258`, texto blanco mate cálido `#E8EDF2` y acentos discretos verde `#6EA88A`, ámbar `#C9923A` y carmesí `#C95B5B`.
- **Tipografía y jerarquía**: `Space Grotesk` para títulos y botones principales, `JetBrains Mono` con números tabulares en HUD y distancias para evitar saltos visuales.
- **Pulido visual de la escena 3D**:
  - **Luces de ala**: Esferas pequeñas de baja geometría en puntas de ala con halo aditivo suave y discreto (sin cubos grandes).
  - **Estrellas nocturnas**: Puntos circulares suaves por distancia radial en shader con variación sutil de brillo y opacidad (sin cuadros pixelados).
  - **Entorno vivo y costero**: Espuma suave en la línea de costa, mayor contraste entre roca árida, bosque y nieve, niebla azulada calibrada para vuelos largos de 20–30 km, hangares, terminales, mangas de viento animadas, agrupaciones de casas, carreteras simples, faros costeros y molinos con aspas giratorias.
  - **Cielo y agua en escala Auto/Alto**: Escala de resolución dinámica guiada por *frame time* suavizado para sostener 45–60 FPS; *Ultra* prioriza máximo detalle visual.

## 3. Decisiones clave y compensaciones

- **Floating Origin (`Double` → `Float`) para el mapa de 20–30 km**
  - *Enfoque elegido*: Almacenar la posición absoluta del avión y entidades en coordenadas `Double` y recentrar el origen relativo enviado al renderizador OpenGL ES 3.0 al alejarse de la celda actual (mientras el muestreador de terreno y las mallas de chunk evalúan con precisión relativa).
  - *Por qué*: Evita vibración de vértices (*z-fighting* y *jitter* de cámara) al volar a 25 km del origen sin encarecer el renderizado móvil.
  - *Alternativa descartada*: Seguir usando solo `Float` absoluto, que degrada precisión en el shader y produce temblores en superficies finas.
- **Modo Combate estrictamente desacoplado y seguro para Play**
  - *Enfoque elegido*: Blancos de entrenamiento/patrulla (drones, globos aerostáticos y módulos terrestres sin elementos violentos ni realistas), trazadoras discretas, misil ligero guiado y estado encapsulado solo cuando el modo activo es *Combate*.
  - *Por qué*: Mantiene limpia la experiencia de exploración y cumple de forma natural con el techo de contenido familiar/PG-13.
- **Persistencia local con DataStore Preferences**
  - *Enfoque elegido*: Guardar puntos de vuelo, niveles 1–5 por aeronave (6 × 4 categorías), preferencia de unidades, modo de física y aeródromo inicial dentro del repositorio `DataStore` existente.
  - *Por qué*: Cero dependencias nuevas, arranque inmediato sin login y persistencia fiable entre sesiones.

## 4. Arquitectura técnica y estrategia de datos

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                          UI Compose (MD3 mate)                          │
│  Menú (6 aviones · 4 aeródromos · Mejoras) │ HUD SI/KT │ Asistentes     │
│  Controles táctiles │ Botones Combate (solo en Combate) │ Mapa táctico  │
└───────────────────────────────────┬─────────────────────────────────────┘
                                    │ StateFlow / acciones
┌───────────────────────────────────▼─────────────────────────────────────┐
│                          Coordinador (ViewModel)                        │
│  Física 120 Hz + Floating Origin (Double->Float) │ DataStore (Mejoras)  │
│  Modos (Libre/Aterrizaje/Aros/Emerg./Tutorial/Combate) │ ATC & Audio    │
└───────────┬───────────────────────┬──────────────────────────┬──────────┘
            │                       │                          │
┌───────────▼───────────┐ ┌─────────▼──────────┐ ┌─────────────▼──────────┐
│   Física & Catálogo   │ │  Mundo 25–30 km    │ │   Render GLES 3.0      │
│ • 6 AircraftSpec      │ │ • 4 Aeródromos     │ │ • Esferas nav + halo   │
│ • Anfibio en agua     │ │ • Biomas + cañón   │ │ • Estrellas circulares │
│ • Fácil / Realista    │ │ • Hangar/Terminal/ │ │ • 6 modelos PBR suaves │
│ • Auto Despegar /     │ │   Faro/Molinos/    │ │ • Espuma costera       │
│   Auto Aterrizar      │ │   Casas/Carreteras │ │ • Frame-time dyn res   │
│ • Sistema Combate     │ │ • Drones / Globos  │ │ • Trazadoras y misil   │
└───────────────────────┘ └────────────────────┘ └────────────────────────┘
```

### Modelo de datos y estado
- **Catálogo de 6 aeronaves**: `CESSNA` (Avioneta clásica), `SEAPLANE` (Hidroavión anfibio con flotadores), `TURBOPROP` (Bimotor de transporte), `JET` (Jet privado ligero), `FIGHTER` (Caza interceptor) y `STEALTH` (Caza furtivo de combate).
- **Mejoras por aeronave (`AircraftUpgrades`)**: Cuatro niveles `[1..5]` por avión (`engine`, `agility`, `fuel`, `stability`) que multiplican de forma real empuje/velocidad, tasas de giro, capacidad/consumo de combustible y amortiguación/frenado en el motor de física.
- **Mundo ampliado (4 aeródromos en radio de 20–30 km)**:
  - **Costa Sur (`SCSC`)**: Puerto costero y faro con haz suave.
  - **Sierra Norte (`SSSN`)**: Valle alpino rodeado de cumbres nevadas (~8 km al norte/noreste).
  - **Lago Esmeralda (`SSLE`)**: Zona lacustre con islas y puente hacia el noroeste (~21 km).
  - **Meseta Este (`SSME`)**: Cañón árido y meseta rocosa rojiza hacia el este (~24 km).
- **Asistentes de vuelo (`AssistPhase`)**: Estados claros (`NONE`, `AUTO_TAKEOFF`, `AUTO_LANDING`) integrados al paso de 120 Hz. *Despegar* acelera progresivamente, mantiene rumbo centrado en pista, rota al alcanzar velocidad y repliega el tren al subir. *Aterrizar* selecciona el aeródromo más cercano, alinea rumbo y senda de planeo, despliega flaps/tren, frena y se detiene suavemente.
- **Entidades de Combate (`CombatState`)**: Lista preasignada de drones y globos patrullando + blancos terrestres con indicador de distancia/proyección 2D en pantalla, proyectiles trazadores rápidos, misiles guiados por persecución proporcional suave y conteo de bajas/puntuación que suma puntos de mejora al instante.
