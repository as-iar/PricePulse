package com.aswin.pricepulse

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt
import java.util.concurrent.TimeUnit

data class Item(
    val id: Long,
    val url: String,
    val store: String,
    val title: String,
    val image: String?,
    val price: Double,
    val mrp: Double?,
    val firstPrice: Double,
    val target: Double?,
    val history: List<Pair<Long, Double>>, // (time, price), appended only when the price changes
    val lastChecked: Long,
    val failed: Boolean,
    val anchor: String? = null, // set when the user picked the price by hand; see Scraper.priceAt
) {
    val lowest get() = history.minOf { it.second }
    val highest get() = history.maxOf { it.second }
    /** Drop % against MRP when the store shows one, else against the price when you added it. */
    val dropPct get() = ((mrp ?: firstPrice) - price).takeIf { it > 0 }?.let { Math.round(it / (mrp ?: firstPrice) * 100).toInt() } ?: 0
}

/** Thrown by [Tracker.add] when the store parser can't find the price, so the user can pick it from [options]. */
class PickPrice(val url: String, val store: String, val title: String, val image: String?, val options: List<Scraper.Candidate>) :
    Exception("Couldn't find the price automatically")

/** One notification that was sent, kept for the in-app history screen. */
data class Alert(val time: Long, val title: String, val text: String, val url: String)

object Tracker {
    private val mutex = Mutex()
    private val checking = Mutex()
    val busy = MutableStateFlow(false)
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items
    private var loaded = false
    private lateinit var file: File
    private lateinit var alertFile: File
    private val _alerts = MutableStateFlow<List<Alert>>(emptyList())
    val alerts: StateFlow<List<Alert>> = _alerts // newest first

    suspend fun init(ctx: Context) = mutex.withLock {
        if (loaded) return@withLock
        Prefs.init(ctx)
        file = File(ctx.filesDir, "items.json")
        alertFile = File(ctx.filesDir, "alerts.json")
        _items.value = withContext(Dispatchers.IO) { if (file.exists()) decode(file.readText()) else emptyList() }
        _alerts.value = withContext(Dispatchers.IO) { if (alertFile.exists()) decodeAlerts(JSONArray(alertFile.readText())) else emptyList() }
        loaded = true
    }

    private suspend fun update(f: (List<Item>) -> List<Item>) = mutex.withLock {
        _items.value = f(_items.value)
        val json = encode(_items.value)
        withContext(Dispatchers.IO) { writeAtomic(file, json) }
    }

    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f) // atomic replace so a kill mid-write never loses data
    }

    private suspend fun logAlert(a: Alert) = mutex.withLock {
        _alerts.value = (listOf(a) + _alerts.value).take(500) // capped at 500, raise if anyone scrolls that far
        val json = encodeAlerts(_alerts.value)
        withContext(Dispatchers.IO) { writeAtomic(alertFile, json) }
    }

    suspend fun clearAlerts() = mutex.withLock {
        _alerts.value = emptyList()
        withContext(Dispatchers.IO) { writeAtomic(alertFile, "[]") }
    }

    /** Everything needed to rebuild the app's data on another phone. */
    fun exportJson(): String = JSONObject()
        .put("version", 1)
        .put("items", JSONArray(encode(_items.value)))
        .put("alerts", JSONArray(encodeAlerts(_alerts.value)))
        .toString(2)

    /** Merges a backup in: products already tracked (same link) are kept as they are. Returns how many were added. */
    suspend fun importJson(ctx: Context, text: String): Int {
        init(ctx)
        val o = JSONObject(text)
        val incoming = decode(o.getJSONArray("items").toString())
        var added = 0
        update { cur ->
            val urls = cur.map { it.url }.toSet()
            val ids = cur.map { it.id }.toMutableSet()
            cur + incoming.filter { it.url !in urls }.map { i ->
                added++
                var id = i.id
                while (!ids.add(id)) id++ // ids must stay unique across the merge
                i.copy(id = id)
            }
        }
        o.optJSONArray("alerts")?.let { a ->
            val merged = (decodeAlerts(a) + _alerts.value).distinct().sortedByDescending { it.time }
            mutex.withLock {
                _alerts.value = merged.take(500)
                val json = encodeAlerts(_alerts.value)
                withContext(Dispatchers.IO) { writeAtomic(alertFile, json) }
            }
        }
        return added
    }

    /** Fetches the product and adds it. Throws with a readable message on failure. */
    suspend fun add(ctx: Context, input: String, target: Double?): Item {
        init(ctx)
        val raw = Scraper.firstUrl(input) ?: error("No link found")
        Scraper.storeOf(raw) ?: error("Only Amazon, Flipkart and Myntra links are supported")
        val (finalUrl, html) = withContext(Dispatchers.IO) { Scraper.fetch(raw) }
        val store = Scraper.storeOf(finalUrl) ?: error("Link didn't lead to a supported store")
        val url = Scraper.canonical(finalUrl)
        if (_items.value.any { it.url == url }) error("Already tracking this")
        val s = Scraper.parse(store, html) ?: run {
            val opts = Scraper.candidates(html)
            if (opts.isEmpty()) error("Couldn't read the price, the store may have blocked the request, try again")
            val (title, image) = Scraper.basics(html)
            throw PickPrice(url, store, title, image, opts)
        }
        return insert(Item(0, url, store, s.title, s.image, s.price, s.mrp, s.price, target, emptyList(), 0, false))
    }

    suspend fun addPicked(ctx: Context, p: PickPrice, c: Scraper.Candidate, target: Double?): Item {
        init(ctx)
        return insert(Item(0, p.url, p.store, p.title, p.image, c.price, null, c.price, target, emptyList(), 0, false, c.anchor))
    }

    private suspend fun insert(i: Item): Item {
        val now = System.currentTimeMillis()
        val item = i.copy(id = now, history = listOf(now to i.price), lastChecked = now)
        update { it + item }
        return item
    }

    suspend fun delete(ctx: Context, id: Long) { init(ctx); update { l -> l.filterNot { it.id == id } } }

    suspend fun setTarget(ctx: Context, id: Long, target: Double?) {
        init(ctx); update { l -> l.map { if (it.id == id) it.copy(target = target) else it } }
    }

    /** Checks every item; notifies on drops. Safe to call from the worker and the UI. */
    suspend fun checkAll(ctx: Context) {
        if (!checking.tryLock()) return // a check is already running (worker vs. manual refresh)
        busy.value = true
        try { checkAllLocked(ctx) } finally { busy.value = false; checking.unlock() }
    }

    private suspend fun read(ctx: Context, item: Item): Snapshot? = runCatching {
        val (_, html) = withContext(Dispatchers.IO) { Scraper.fetch(item.url) }
        // a hand-picked price never falls back to the parser, which may read a different price
        val snap = if (item.anchor != null) Scraper.priceAt(html, item.anchor)?.let { Snapshot(item.title, it, null, item.image) }
            else Scraper.parse(item.store, html)
        // keep the page that failed to parse, for debugging markup changes (adb run-as ... cat cache/fail-*.html)
        snap ?: null.also { File(ctx.cacheDir, "fail-${item.store}.html").writeText(html) }
    }.onFailure { File(ctx.cacheDir, "fail-${item.store}.html").writeText(it.toString()) }.getOrNull()

    /** A changed price counts only if a second read agrees. A second read back at [old] means the first was a glitch; anything else is a failed check. */
    fun settle(old: Double, first: Snapshot, second: Snapshot?): Snapshot? =
        second?.takeIf { it.price == first.price || it.price == old }

    private suspend fun checkAllLocked(ctx: Context) {
        init(ctx)
        for ((i, item) in _items.value.withIndex()) {
            if (i > 0) delay(1500) // be gentle so stores don't start blocking us
            var snap = read(ctx, item)
            if (snap != null && snap.price != item.price) {
                delay(5000)
                snap = settle(item.price, snap, read(ctx, item))
            }
            val now = System.currentTimeMillis()
            update { l ->
                l.map { cur ->
                    if (cur.id != item.id) cur
                    else if (snap == null) cur.copy(failed = true, lastChecked = now)
                    else cur.copy(
                        title = snap.title, image = snap.image ?: cur.image, price = snap.price,
                        mrp = snap.mrp, lastChecked = now, failed = false,
                        history = if (snap.price != cur.price) cur.history + (now to snap.price) else cur.history,
                    )
                }
            }
            if (snap != null && snap.price != item.price) alert(ctx, item, snap.price)
        }
    }

    /** Picks the single most important alert for a price change, if the user enabled that kind. */
    fun alertTitle(item: Item, newPrice: Double, n: Map<String, Boolean>): String? {
        val pct = (newPrice - item.price) / item.price * 100
        val p = kotlin.math.abs(pct).let { if (it < 1) "%.1f".format(it) else it.roundToInt().toString() }
        val hitTarget = item.target != null && newPrice <= item.target && item.price > item.target
        return when {
            hitTarget && n["target"] == true -> "🎯 Target hit: ${item.title}"
            kotlin.math.abs(pct) >= 5 && n["sig"] == true -> "${if (pct < 0) "↓" else "↑"} $p% change: ${item.title}"
            pct < 0 && pct > -1 -> null // too small to bother anyone
            pct < 0 && n["drop"] == true -> "↓ $p% drop: ${item.title}"
            pct > 0 && n["rise"] == true -> "↑ $p% increase: ${item.title}"
            else -> null
        }
    }

    private suspend fun alert(ctx: Context, item: Item, newPrice: Double) {
        val title = alertTitle(item, newPrice, Prefs.notify) ?: return
        val text = "${inr(item.price)} → ${inr(newPrice)} on ${item.store.lowercase().replaceFirstChar { it.uppercase() }}"
        logAlert(Alert(System.currentTimeMillis(), title, text, item.url))
        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("drops", "Price alerts", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(
            ctx, item.id.toInt(), Intent(Intent.ACTION_VIEW, Uri.parse(item.url)), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, "drops")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(item.id.toInt(), n)
    }

    fun schedule(ctx: Context, minutes: Long, replace: Boolean) {
        val req = PeriodicWorkRequestBuilder<CheckWorker>(minutes, TimeUnit.MINUTES)
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "check", if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req,
        )
    }

    private fun encode(items: List<Item>) = JSONArray(items.map { i ->
        JSONObject().put("id", i.id).put("url", i.url).put("store", i.store).put("title", i.title)
            .put("image", i.image).put("price", i.price).put("mrp", i.mrp).put("firstPrice", i.firstPrice)
            .put("target", i.target).put("lastChecked", i.lastChecked).put("failed", i.failed).put("anchor", i.anchor)
            .put("history", JSONArray(i.history.map { JSONArray().put(it.first).put(it.second) }))
    }).toString()

    private fun encodeAlerts(a: List<Alert>) = JSONArray(a.map {
        JSONObject().put("time", it.time).put("title", it.title).put("text", it.text).put("url", it.url)
    }).toString()

    private fun decodeAlerts(a: JSONArray) = (0 until a.length()).map { k ->
        a.getJSONObject(k).let { Alert(it.getLong("time"), it.getString("title"), it.getString("text"), it.getString("url")) }
    }

    private fun decode(s: String): List<Item> {
        val a = JSONArray(s)
        return (0 until a.length()).map { k ->
            val o = a.getJSONObject(k)
            val h = o.getJSONArray("history")
            Item(
                o.getLong("id"), o.getString("url"), o.getString("store"), o.getString("title"),
                o.optString("image").ifEmpty { null }, o.getDouble("price"),
                o.optDouble("mrp").takeUnless { it.isNaN() }, o.getDouble("firstPrice"),
                o.optDouble("target").takeUnless { it.isNaN() },
                (0 until h.length()).map { h.getJSONArray(it).let { p -> p.getLong(0) to p.getDouble(1) } },
                o.getLong("lastChecked"), o.getBoolean("failed"), o.optString("anchor").ifEmpty { null },
            )
        }
    }
}

class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Tracker.checkAll(applicationContext)
        return Result.success()
    }
}

fun inr(v: Double): String = "₹" + java.text.NumberFormat.getIntegerInstance(java.util.Locale("en", "IN")).format(v.toLong())
