package com.cloudgather.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*

@Composable
fun StorageScreen(vm: AppViewModel) {
    val stats = remote(vm, "/files/stats")
    val trash = remote(vm, "/trash?limit=1")

    RemoteContent(stats) { data ->
        val usage = data.optJSONObject("usage") ?: org.json.JSONObject()
        val limits = data.optJSONObject("limits") ?: org.json.JSONObject()
        val plan = data.optJSONObject("plan") ?: org.json.JSONObject()
        val used = usage.optLong("storageBytes")
        val quota = limits.optLong("storageBytes")
        val files = usage.optInt("fileCount")
        val percent = data.optInt("storage_percent")
        val categories = data.rows("by_category").map { it.text("category") to it.optLong("bytes") }
        val providers = data.rows("by_provider").map { (it.text("provider_name").ifBlank { "CloudGather" }) to it.optLong("bytes") }
        val largest = data.rows("largest_files").map(CloudFile::from)

        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${formatBytes(used)} used", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "of ${formatBytes(quota)} on the ${plan.text("name", "Free")} plan · $percent%",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LabelledProgress(used, quota)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatCard("$files", "Files", Modifier.weight(1f))
                            StatCard(formatBytes(trash.data?.optLong("bytes") ?: 0), "In trash", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }

            if (categories.isNotEmpty()) {
                item { SectionTitle("By file type", "What is taking up space") }
                val max = categories.maxOf { it.second }.coerceAtLeast(1)
                items(categories.mapIndexed { index, pair -> index to pair }) { (index, pair) ->
                    CategoryBar(pair.first.replaceFirstChar(Char::uppercase).ifBlank { "Other" }, pair.second, max, palette[index % palette.size])
                }
            }

            if (providers.isNotEmpty()) {
                item { SectionTitle("By cloud", "Where the bytes live") }
                val max = providers.maxOf { it.second }.coerceAtLeast(1)
                items(providers.mapIndexed { index, pair -> index to pair }) { (index, pair) ->
                    CategoryBar(pair.first, pair.second, max, palette[(index + 1) % palette.size])
                }
            }

            if (largest.isNotEmpty()) {
                item { SectionTitle("Largest files", "Easy wins when you need room") }
                items(largest, key = { it.id }) { file ->
                    ListItem(
                        headlineContent = { Text(file.name, maxLines = 1) },
                        supportingContent = { Text(formatBytes(file.size)) },
                        leadingContent = { Icon(fileIcon(file.mime, false), null) },
                    )
                }
            }

            if (quota > 0 && used.toDouble() / quota > 0.8) {
                item {
                    InfoCard(
                        "Running low on space",
                        "Empty the trash or upgrade for more storage.",
                        leading = Icons.Outlined.Warning,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        onClick = { vm.say("Open Trash from the Account tab to free space.") },
                    )
                }
            }

            item {
                OutlinedButton(onClick = { stats.retry++ }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Refresh, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Recalculate")
                }
            }
        }
    }
}

private val palette = listOf(Color(0xFF5058D9), Color(0xFF137B68), Color(0xFF9A5B00), Color(0xFF7B4E9B), Color(0xFF4A6D8C))

@Composable
private fun CategoryBar(label: String, value: Long, max: Long, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(formatBytes(value), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(Modifier.fillMaxWidth((value.toFloat() / max).coerceIn(0.02f, 1f)).fillMaxHeight().background(color))
        }
    }
}
