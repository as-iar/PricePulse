package com.aswin.pricepulse

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf

/** Settings, held as Compose state so the UI updates instantly, and written through to SharedPreferences. */
object Prefs {
    private lateinit var sp: SharedPreferences

    val theme = mutableStateOf("dark") // system | light | dark
    val accent = mutableStateOf(2)     // index into ACCENTS
    val interval = mutableLongStateOf(30)
    val notify = mutableStateMapOf<String, Boolean>()
    val alertsSeen = mutableLongStateOf(0) // time of the newest alert the user has looked at

    private val NOTIFY_DEFAULTS = mapOf("drop" to true, "rise" to false, "sig" to false, "target" to true)

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        sp = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        theme.value = sp.getString("theme", "dark")!!
        accent.value = sp.getInt("accent", 2)
        interval.longValue = sp.getLong("interval", 30)
        NOTIFY_DEFAULTS.forEach { (k, d) -> notify[k] = sp.getBoolean("n_$k", d) }
        alertsSeen.longValue = sp.getLong("alertsSeen", 0)
    }

    fun setTheme(v: String) { theme.value = v; sp.edit().putString("theme", v).apply() }
    fun setAccent(v: Int) { accent.value = v; sp.edit().putInt("accent", v).apply() }
    fun setInterval(v: Long) { interval.longValue = v; sp.edit().putLong("interval", v).apply() }
    fun setNotify(k: String, v: Boolean) { notify[k] = v; sp.edit().putBoolean("n_$k", v).apply() }
    fun setAlertsSeen(v: Long) { alertsSeen.longValue = v; sp.edit().putLong("alertsSeen", v).apply() }
}
