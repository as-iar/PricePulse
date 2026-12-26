package com.aswin.pricepulse

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val INTERVALS = listOf(15L to "15m", 30L to "30m", 60L to "1hr", 120L to "2hr", 180L to "3hr", 360L to "6hr", 720L to "12hr")

@Composable
private fun TopBar(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        SquareButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
        Spacer(Modifier.width(16.dp))
        Tag(title, size = 20)
        Spacer(Modifier.weight(1f))
        action()
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Tag(title, Modifier.padding(start = 4.dp, bottom = 10.dp))
    Column(Modifier.fillMaxWidth().card(24.dp).padding(vertical = 20.dp), content = content)
    Spacer(Modifier.height(28.dp))
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(16.dp, 18.dp), color = P.line.copy(alpha = .25f))

@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(onBack: () -> Unit, onHistory: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { it.write(Tracker.exportJson()) } }
            .onSuccess { Toast.makeText(ctx, "Backup saved", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(ctx, "Backup failed: ${it.message}", Toast.LENGTH_LONG).show() }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { Tracker.importJson(ctx, ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }) }
                .onSuccess { Toast.makeText(ctx, "Restored $it new product${if (it == 1) "" else "s"}", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(ctx, "Not a PricePulse backup", Toast.LENGTH_LONG).show() }
        }
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar("Settings", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            Section("Appearance") {
                Box(Modifier.padding(horizontal = 16.dp)) { Label("Theme") }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(Triple("system", "◐", "System"), Triple("light", "☀\uFE0E", "Light"), Triple("dark", "☾", "Dark")).forEach { (k, g, l) ->
                        val sel = Prefs.theme.value == k
                        Column(
                            Modifier.weight(1f).chunky(if (sel) P.selBg else P.chip, P.line, P.shadow, 16.dp)
                                .clickable { Prefs.setTheme(k) }.padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val c = if (sel) P.selText else P.text
                            Text(g, color = c, fontSize = 24.sp)
                            Text(l, color = c, fontFamily = Display, fontSize = 16.sp)
                        }
                    }
                }
                Divider()
                Box(Modifier.padding(horizontal = 16.dp)) { Label("Accent color") }
                Spacer(Modifier.height(14.dp))
                ACCENTS.chunked(5).forEachIndexed { row, colors ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        colors.forEachIndexed { col, c ->
                            val i = row * 5 + col
                            val sel = Prefs.accent.value == i
                            Box(
                                Modifier.size(52.dp).clip(CircleShape).background(c)
                                    .then(if (sel) Modifier.border(3.dp, P.selBg, CircleShape) else Modifier)
                                    .clickable { Prefs.setAccent(i) },
                                contentAlignment = Alignment.Center,
                            ) { if (sel) Icon(Icons.Default.Check, "Selected", tint = Color.White) }
                        }
                    }
                }
            }

            Section("Defaults") {
                Box(Modifier.padding(horizontal = 16.dp)) { Label("Check interval") }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    INTERVALS.forEach { (m, l) ->
                        Chip(l, Prefs.interval.longValue == m) {
                            Prefs.setInterval(m)
                            Tracker.schedule(ctx, m, replace = true)
                        }
                    }
                    Spacer(Modifier.width(6.dp)) // room for the last chip's shadow
                }
                Divider()
                val pm = ctx.getSystemService(PowerManager::class.java)
                val unrestricted = pm.isIgnoringBatteryOptimizations(ctx.packageName)
                ToggleRow(
                    if (unrestricted) "✓" else "!", if (unrestricted) P.greenBg else P.redBg, if (unrestricted) P.green else P.red,
                    "Background checks", if (unrestricted) "Unrestricted, Samsung won't pause them" else "Tap to stop Samsung pausing checks",
                    checked = null,
                ) {
                    if (!unrestricted) ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                }
            }

            Section("Notifications") {
                val rows = listOf(
                    listOf("drop", "↘", "Price Drop", "Notify me when prices fall"),
                    listOf("rise", "↗", "Price Increase", "When price goes up"),
                    listOf("sig", "〰", "Significant Change", "Alert for changes over 5%"),
                    listOf("target", "◎", "Target Hit", "Notify when price hits your target"),
                )
                val tints = listOf(P.greenBg to P.green, P.redBg to P.red, Color(0xFF1E2F4D) to Color(0xFF6FA3F0), Color(0xFF47233A) to Color(0xFFE57BB0))
                rows.forEachIndexed { i, (k, g, t, s) ->
                    if (i > 0) Divider()
                    ToggleRow(g, tints[i].first, tints[i].second, t, s, Prefs.notify[k] == true) { Prefs.setNotify(k, it) }
                }
                Divider()
                ToggleRow("", P.chip, P.text, "Notification history", "Every alert PricePulse has sent", checked = null, icon = Icons.Default.Notifications) { onHistory() }
            }

            Section("Backup & Restore") {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    BigButton("⇪", "Backup", Modifier.weight(1f)) { backup.launch("pricepulse-backup.json") }
                    BigButton("↺", "Restore", Modifier.weight(1f)) { restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.chunky(if (selected) P.selBg else P.chip, P.line, P.shadow, 14.dp, 2.dp)
            .clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        color = if (selected) P.selText else P.text, fontFamily = Display, fontSize = 18.sp,
    )
}

/** Icon tile + title/subtitle + switch. With checked = null it's a plain tappable row. */
@Composable
private fun ToggleRow(
    glyph: String, tileBg: Color, tileFg: Color, title: String, sub: String, checked: Boolean?,
    icon: ImageVector? = null, onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(checked?.not() ?: true) }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).chunky(tileBg, P.line, P.shadow, 12.dp, 2.dp), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, null, tint = tileFg, modifier = Modifier.size(26.dp))
            else Text(glyph, color = tileFg, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = P.text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(sub, color = P.muted, fontSize = 14.sp)
        }
        if (checked != null) Switch(
            checked, onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = P.accent, checkedThumbColor = Color(0xFF1C1915), checkedBorderColor = P.line,
                uncheckedTrackColor = P.chip, uncheckedThumbColor = P.muted, uncheckedBorderColor = P.line,
            ),
        ) else Text("›", color = P.muted, fontSize = 28.sp)
    }
}

@Composable
private fun BigButton(glyph: String, label: String, m: Modifier, onClick: () -> Unit) {
    Column(
        m.chunky(P.chip, P.line, P.shadow, 18.dp).clickable(onClick = onClick).padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(glyph, color = P.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(label.uppercase(), color = P.text, fontFamily = Display, fontSize = 18.sp, letterSpacing = 2.sp)
    }
}

@Composable
fun AlertsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val alerts by Tracker.alerts.collectAsState()
    LaunchedEffect(alerts) { alerts.firstOrNull()?.let { Prefs.setAlertsSeen(it.time) } }
    var confirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar("Alerts", onBack) {
            if (alerts.isNotEmpty()) SquareButton(Icons.Default.Delete, "Clear history", { confirm = true })
        }
        if (alerts.isEmpty()) Text(
            "No alerts yet.\nPrice drops and other alerts you've turned on in Settings will show up here.",
            Modifier.fillMaxWidth().padding(32.dp), color = P.muted, textAlign = TextAlign.Center,
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(alerts) { a ->
                val up = a.title.startsWith("↑")
                val target = a.title.startsWith("🎯")
                Row(
                    Modifier.fillMaxWidth().card(18.dp).clickable { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.url))) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(44.dp).chunky(if (up) P.redBg else if (target) Color(0xFF47233A) else P.greenBg, P.line, P.shadow, 12.dp, 2.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(if (target) "◎" else if (up) "↗" else "↘", color = if (up) P.red else if (target) Color(0xFFE57BB0) else P.green, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.title, color = P.text, fontWeight = FontWeight.Bold, maxLines = 2)
                        Text(a.text, color = P.muted, fontSize = 14.sp)
                        Text(ago(a.time), color = P.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Clear alert history?") },
        confirmButton = { TextButton({ scope.launch { Tracker.clearAlerts() }; confirm = false }) { Text("Clear", color = P.red) } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}
