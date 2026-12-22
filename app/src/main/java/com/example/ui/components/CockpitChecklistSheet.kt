package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.modes.ChecklistItem
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/** Checklist interactivo de despegue en español con estilo Material 3 mate. */
@Composable
fun CockpitChecklistSheet(
    items: List<ChecklistItem>,
    onToggleItem: (String) -> Unit,
    onReset: () -> Unit,
    onRequestAtc: () -> Unit,
    onClose: () -> Unit
) {
    val done = items.count { it.checked }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = CockpitDeep.copy(alpha = 0.96f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.6f)),
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Checklist de despegue", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text(
                            "$done / ${items.size} verificaciones listas",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (done == items.size) AvionicsGreen else TextSecondary
                        )
                    }
                    IconButton(onClick = onClose, modifier = Modifier.testTag("close_checklist_button")) {
                        Icon(Icons.Outlined.Close, contentDescription = "Cerrar checklist", tint = TextPrimary)
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 10.dp).weight(1f, fill = false)
                ) {
                    items(items, key = { it.id }) { item ->
                        Surface(
                            color = if (item.checked) Color(0xFF233E33) else CockpitSurface,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleItem(item.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = if (item.checked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (item.checked) AvionicsGreen else TextSecondary
                                )
                                Column {
                                    Text(item.title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text(item.detail, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onReset) { Text("Reiniciar lista", color = TextSecondary) }
                    Button(
                        onClick = onRequestAtc,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AvionicsBlue,
                            contentColor = Color(0xFF0E141A)
                        ),
                        modifier = Modifier.height(48.dp).testTag("checklist_atc_button")
                    ) {
                        Text("Pedir permiso ATC")
                    }
                }
            }
        }
    }
}
