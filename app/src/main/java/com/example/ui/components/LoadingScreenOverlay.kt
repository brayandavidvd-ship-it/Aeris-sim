package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Pantalla de carga completa Material You pizarra mate con progreso real [0..1],
 * mensajes rotativos cada ~1.5 s (con frases dedicadas para Ultra) y crossfade ~300 ms.
 */
@Composable
fun LoadingScreenOverlay(
    visible: Boolean,
    progress: Float,
    isUltra: Boolean,
    statusLabel: String? = null,
    modifier: Modifier = Modifier
) {
    val messages = remember(isUltra) {
        if (isUltra) {
            listOf(
                "Generando terreno y relieves en alta definición...",
                "Construyendo cabina 3D y relojes en vivo...",
                "Poblando ciudades, carreteras y granjas solares...",
                "Encendiendo aerogeneradores y tráfico marítimo...",
                "Preparando caché de mapa 2.5D y sombras duales..."
            )
        } else {
            listOf(
                "Generando terreno alrededor de la pista...",
                "Preparando hangar, aeronave y cabina 3D...",
                "Sincronizando clima, atmósfera y tráfico aéreo...",
                "Construyendo caché de navegación 2.5D..."
            )
        }
    }
    var msgIndex by remember(isUltra) { mutableIntStateOf(0) }
    LaunchedEffect(visible, isUltra) {
        while (visible) {
            delay(1500L)
            msgIndex = (msgIndex + 1) % messages.size
        }
    }
    val smoothProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220),
        label = "loading_progress"
    )

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(300)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CockpitDeep)
                .safeDrawingPadding()
                .testTag("loading_screen_overlay"),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = CockpitSurface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.45f)),
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth(0.86f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "AERIS SIM",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 3.sp
                        ),
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isUltra) "Preparando entorno Ultra" else "Preparando vuelo",
                        style = MaterialTheme.typography.labelLarge,
                        color = AvionicsBlue
                    )
                    Spacer(Modifier.height(22.dp))
                    LinearProgressIndicator(
                        progress = { smoothProgress },
                        color = AvionicsBlue,
                        trackColor = CockpitDeep.copy(alpha = 0.72f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .testTag("loading_progress_bar")
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusLabel ?: messages[msgIndex],
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${(smoothProgress * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                }
            }
        }
    }
}
