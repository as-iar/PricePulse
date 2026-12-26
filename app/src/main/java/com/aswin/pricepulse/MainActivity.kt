package com.aswin.pricepulse

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val shared = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Prefs.init(this)
        Tracker.schedule(this, Prefs.interval.longValue, replace = false)
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
            .launch(Manifest.permission.POST_NOTIFICATIONS)
        shared.value = sharedText(intent)
        setContent { PulseTheme { App(shared) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shared.value = sharedText(intent)
    }

    private fun sharedText(i: Intent?) = if (i?.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT) else null
}

@Composable
private fun App(shared: MutableState<String?>) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Tracker.init(ctx) }
    var screen by rememberSaveable { mutableStateOf("main") }
    BackHandler(screen != "main") { screen = "main" }
    Box(Modifier.fillMaxSize().grain()) {
        when (screen) {
            "settings" -> SettingsScreen(onBack = { screen = "main" }, onHistory = { screen = "alerts" })
            "alerts" -> AlertsScreen(onBack = { screen = "main" })
            else -> MainScreen(shared, onSettings = { screen = "settings" }, onAlerts = { screen = "alerts" })
        }
    }
}

@Composable
private fun MainScreen(shared: MutableState<String?>, onSettings: () -> Unit, onAlerts: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by Tracker.items.collectAsState()
    val alerts by Tracker.alerts.collectAsState()
    val busy by Tracker.busy.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var filter by rememberSaveable { mutableStateOf("All") }
    val unread = (alerts.firstOrNull()?.time ?: 0) > Prefs.alertsSeen.longValue

    val shown = when (filter) {
        "Drops" -> items.filter { it.dropPct > 0 }
        "Failed" -> items.filter { it.failed }
        else -> items
    }.sortedByDescending { it.dropPct }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tag("PricePulse", bg = P.accent, fg = Color(0xFF1C1915), size = 22)
                    Spacer(Modifier.weight(1f))
                    SquareButton(Icons.Default.Notifications, "Alert history", onAlerts, dot = unread)
                    Spacer(Modifier.width(12.dp))
                    SquareButton(Icons.Default.Settings, "Settings", onSettings)
                }
            }
            item { Summary(items, filter) { filter = it } }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HorizontalDivider(Modifier.weight(1f), color = P.line.copy(alpha = .4f))
                    Tag("${if (filter == "All") "Active" else filter} · ${shown.size}", Modifier.padding(horizontal = 10.dp))
                    HorizontalDivider(Modifier.weight(1f), color = P.line.copy(alpha = .4f))
                }
            }
            if (items.isEmpty()) item {
                Text(
                    "Nothing tracked yet.\nShare a product from the Amazon, Flipkart or Myntra app to PricePulse, or tap Add.",
                    Modifier.fillMaxWidth().padding(32.dp), color = P.muted, textAlign = TextAlign.Center,
                )
            }
            items(shown, key = { it.id }) { ItemCard(it) { selected = it.id } }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.weight(1f).height(60.dp).chunky(P.accent, P.line, P.shadow, 16.dp).clickable { adding = true },
                contentAlignment = Alignment.Center,
            ) { Text("+ ADD ANOTHER", color = Color(0xFF1C1915), fontFamily = Display, fontSize = 18.sp, letterSpacing = 2.sp) }
            Box(
                Modifier.size(60.dp).card(16.dp).clickable(enabled = !busy) { scope.launch { Tracker.checkAll(ctx) } },
                contentAlignment = Alignment.Center,
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = P.accent, strokeWidth = 3.dp)
                else Icon(Icons.Default.Refresh, "Check now", tint = P.text, modifier = Modifier.size(28.dp))
            }
        }
    }

    if (adding || shared.value != null) AddDialog(shared.value ?: "") { adding = false; shared.value = null }
    items.firstOrNull { it.id == selected }?.let { DetailDialog(it) { selected = null } }
}

@Composable
fun SquareButton(icon: ImageVector, desc: String, onClick: () -> Unit, dot: Boolean = false) {
    Box {
        Box(Modifier.size(56.dp).card(16.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, desc, tint = P.text, modifier = Modifier.size(28.dp))
        }
        if (dot) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp).size(14.dp).clip(CircleShape).background(P.red))
    }
}

@Composable
private fun Summary(items: List<Item>, filter: String, onFilter: (String) -> Unit) {
    val saved = items.sumOf { (it.firstPrice - it.price).coerceAtLeast(0.0) }
    Column(Modifier.fillMaxWidth().card(22.dp).padding(18.dp)) {
        Label("Saved since adding")
        Text(inr(saved), color = P.text, fontFamily = Display, fontSize = 46.sp)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("${items.size}", "Active", P.chip, P.text, Modifier.weight(1f))
            Stat("${items.count { it.dropPct > 0 }}", "Drops", P.greenBg, P.green, Modifier.weight(1f))
            Stat("-${items.maxOfOrNull { it.dropPct } ?: 0}%", "Best", P.greenBg, P.green, Modifier.weight(1f))
            Stat("${items.count { it.failed }}", "Failed", P.redBg, P.red, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        val line = P.line.copy(alpha = .4f)
        Canvas(Modifier.fillMaxWidth().height(2.dp)) {
            drawLine(line, Offset.Zero, Offset(size.width, 0f), 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("All", "Drops", "Failed").forEach { Pill(it, filter == it) { onFilter(it) } }
        }
    }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.chunky(if (selected) P.selBg else P.chip, P.line, P.shadow, 50.dp, 2.dp)
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
        color = if (selected) P.selText else P.text, fontWeight = FontWeight.Bold, fontSize = 16.sp,
    )
}

@Composable
private fun Stat(value: String, label: String, bg: Color, fg: Color, m: Modifier) {
    Column(m.chunky(bg, P.line, P.shadow, 14.dp, 2.dp).padding(horizontal = 10.dp, vertical = 12.dp)) {
        Text(value, color = fg, fontFamily = Display, fontSize = 20.sp, maxLines = 1, softWrap = false)
        Text(label.uppercase(), color = fg.copy(alpha = .85f), fontFamily = Display, fontSize = 9.sp, letterSpacing = 1.sp, maxLines = 1)
    }
}

@Composable
private fun ItemCard(item: Item, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().chunky(P.card, if (item.failed) P.red else P.line, P.shadow, 20.dp)
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            AsyncImage(
                item.image, null, Modifier.padding(top = 6.dp).size(80.dp).clip(RoundedCornerShape(14.dp)).background(Color.White),
                contentScale = ContentScale.Fit,
            )
            if (item.dropPct > 0) Text(
                "-${item.dropPct}%", Modifier.offset((-6).dp, (-4).dp).chunky(P.greenBg, P.line, P.shadow, 8.dp, 2.dp).padding(horizontal = 6.dp, vertical = 2.dp),
                color = P.green, fontFamily = Display, fontSize = 12.sp, letterSpacing = 1.sp,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = P.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.store, Modifier.clip(RoundedCornerShape(6.dp)).background(P.selBg).padding(horizontal = 7.dp, vertical = 3.dp),
                    color = P.selText, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (item.failed) "check failed" else ago(item.lastChecked),
                    color = if (item.failed) P.red else P.muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace, maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(inr(item.price), color = P.text, fontFamily = Display, fontSize = 21.sp)
            item.mrp?.let { Text(inr(it), color = P.muted, fontSize = 14.sp, textDecoration = TextDecoration.LineThrough) }
        }
    }
}

fun ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when {
        m < 1 -> "just now"
        m < 60 -> "${m}m ago"
        m < 48 * 60 -> "${m / 60}h ago"
        else -> "${m / 1440}d ago"
    }
}

/** Dialog frame in the app's sticker style. */
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(16.dp).fillMaxWidth().card(24.dp).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
        )
    }
}

@Composable
private fun Btn(text: String, m: Modifier = Modifier, bg: Color = P.chip, fg: Color = P.text, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        m.height(52.dp).chunky(bg, P.line, P.shadow, 14.dp).clickable(enabled = enabled, onClick = onClick)
            .then(if (enabled) Modifier else Modifier.background(Color.Black.copy(alpha = .3f))),
        contentAlignment = Alignment.Center,
    ) { Text(text.uppercase(), color = fg, fontFamily = Display, fontSize = 14.sp, letterSpacing = 1.5.sp) }
}

@Composable
private fun AddDialog(initial: String, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf(initial) }
    var target by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf<PickPrice?>(null) }
    fun done(i: Item) { Toast.makeText(ctx, "Tracking at ${inr(i.price)}", Toast.LENGTH_SHORT).show(); onDone() }
    Sheet({ if (!busy) onDone() }) {
        Text(if (pick == null) "Track a product" else "Which one is the price?", fontFamily = Display, fontSize = 22.sp, color = P.text)
        val pk = pick
        if (pk != null) {
            Text(pk.title, color = P.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Couldn't spot it automatically. Tap the amount the store is charging, it'll be tracked from the same spot.", color = P.text, fontSize = 14.sp)
            pk.options.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().chunky(P.chip, P.line, P.shadow, 14.dp, 2.dp).clickable {
                        scope.launch { runCatching { Tracker.addPicked(ctx, pk, c, target.toDoubleOrNull()) }.onSuccess(::done).onFailure { err = it.message; pick = null } }
                    }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(inr(c.price), Modifier.width(96.dp), color = P.accent, fontFamily = Display, fontSize = 17.sp)
                    Text(c.context, Modifier.weight(1f), color = P.muted, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Btn("Back", Modifier.fillMaxWidth()) { pick = null }
            return@Sheet
        }
        OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), label = { Text("Amazon / Flipkart / Myntra link") }, maxLines = 3)
        OutlinedTextField(
            target, { target = it.filter { c -> c.isDigit() } }, Modifier.fillMaxWidth(), label = { Text("Target price (optional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
        )
        err?.let { Text(it, color = P.red) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Btn("Cancel", Modifier.weight(1f), enabled = !busy, onClick = onDone)
            Btn("Track", Modifier.weight(1f), P.accent, Color(0xFF1C1915), enabled = !busy && link.isNotBlank()) {
                busy = true; err = null
                scope.launch {
                    runCatching { Tracker.add(ctx, link, target.toDoubleOrNull()) }
                        .onSuccess(::done)
                        .onFailure { if (it is PickPrice) pick = it else err = it.message ?: "Failed"; busy = false }
                }
            }
        }
    }
}

@Composable
private fun DetailDialog(item: Item, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var target by remember(item.id) { mutableStateOf(item.target?.toLong()?.toString() ?: "") }
    Sheet(onDone) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                item.image, null, Modifier.size(72.dp).chunky(Color.White, P.line, P.shadow, 14.dp, 2.dp).padding(4.dp),
                contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, color = P.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(
                    item.store, Modifier.clip(RoundedCornerShape(6.dp)).background(P.selBg).padding(horizontal = 7.dp, vertical = 3.dp),
                    color = P.selText, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(inr(item.price), fontFamily = Display, fontSize = 34.sp, color = P.text)
            Spacer(Modifier.width(10.dp))
            item.mrp?.let { Text(inr(it), color = P.muted, fontSize = 16.sp, textDecoration = TextDecoration.LineThrough) }
            Spacer(Modifier.weight(1f))
            if (item.dropPct > 0) Text(
                "-${item.dropPct}%", Modifier.chunky(P.greenBg, P.line, P.shadow, 8.dp, 2.dp).padding(horizontal = 8.dp, vertical = 3.dp),
                color = P.green, fontFamily = Display, fontSize = 14.sp,
            )
        }
        Chart(item.history, item.price)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(inr(item.lowest), "Lowest", P.greenBg, P.green, Modifier.weight(1f))
            Stat(inr(item.highest), "Highest", P.redBg, P.red, Modifier.weight(1f))
            Stat(inr(item.firstPrice), "Added at", P.chip, P.text, Modifier.weight(1f))
        }
        Text(
            "${item.history.size} price change${if (item.history.size == 1) "" else "s"} recorded · checked ${ago(item.lastChecked)}",
            color = P.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
        )
        OutlinedTextField(
            target, { target = it.filter { c -> c.isDigit() } }, Modifier.fillMaxWidth(), label = { Text("Target price") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Btn("Open in store", Modifier.weight(1f)) { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url))) }
            Btn("Delete", Modifier.weight(1f), P.redBg, P.red) { scope.launch { Tracker.delete(ctx, item.id) }; onDone() }
        }
        Btn("Save", Modifier.fillMaxWidth(), P.accent, Color(0xFF1C1915)) {
            scope.launch { Tracker.setTarget(ctx, item.id, target.toDoubleOrNull()) }; onDone()
        }
    }
}

@Composable
private fun Chart(history: List<Pair<Long, Double>>, current: Double) {
    // Step chart: each price holds until the next change, extended to "now".
    val pts = history + (System.currentTimeMillis() to current)
    val lo = pts.minOf { it.second }; val hi = pts.maxOf { it.second }
    val t0 = pts.first().first; val t1 = pts.last().first
    val accent = P.accent
    Canvas(Modifier.fillMaxWidth().height(120.dp).chunky(P.chip, P.line, P.shadow, 12.dp, 2.dp).padding(12.dp)) {
        fun x(t: Long) = if (t1 == t0) 0f else (t - t0).toFloat() / (t1 - t0) * size.width
        fun y(p: Double) = if (hi == lo) size.height / 2 else ((hi - p) / (hi - lo) * size.height).toFloat()
        val path = Path().apply {
            moveTo(x(pts[0].first), y(pts[0].second))
            for (i in 1 until pts.size) {
                lineTo(x(pts[i].first), y(pts[i - 1].second))
                lineTo(x(pts[i].first), y(pts[i].second))
            }
        }
        drawPath(path, accent, style = Stroke(5f))
        drawCircle(accent, 8f, Offset(x(t1), y(current)))
    }
}
