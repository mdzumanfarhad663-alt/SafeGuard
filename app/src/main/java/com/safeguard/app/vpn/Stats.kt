package com.safeguard.app.vpn

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Counts blocked requests per day. Stored only on the phone. */
object Stats {
    private lateinit var prefs: SharedPreferences
    private val _today = MutableStateFlow(0)
    val today: StateFlow<Int> = _today

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("sg_stats", Context.MODE_PRIVATE)
        refresh()
    }

    private fun day() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    @Synchronized
    fun refresh() {
        if (!::prefs.isInitialized) return
        _today.value = if (prefs.getString("day", "") == day()) prefs.getInt("count", 0) else 0
    }

    @Synchronized
    fun increment() {
        if (!::prefs.isInitialized) return
        val d = day()
        val c = (if (prefs.getString("day", "") == d) prefs.getInt("count", 0) else 0) + 1
        prefs.edit().putString("day", d).putInt("count", c).apply()
        _today.value = c
    }
}
