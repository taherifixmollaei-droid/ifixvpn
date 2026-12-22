package com.ifixvpn.android.ui

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil

/** Latin digits -> Persian digits. */
fun String.fa(): String {
    val sb = StringBuilder(length)
    for (ch in this) sb.append(if (ch in '0'..'9') '۰' + (ch - '0') else if (ch == '.') '٫' else ch)
    return sb.toString()
}

fun Int.fa(): String = toString().fa()

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d:%02d".format(Locale.US, s / 3600, (s / 60) % 60, s % 60).fa()
}

fun formatBytes(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.1f KB".format(Locale.US, b / 1024.0)
    b < 1024L * 1024 * 1024 -> "%.1f MB".format(Locale.US, b / 1048576.0)
    else -> "%.2f GB".format(Locale.US, b / 1073741824.0)
}.fa()

fun formatSpeed(bps: Long): String = formatBytes(bps) + "/s"

object Expiry {
    private fun parse(iso: String): Long? = try {
        val s = iso.trim().replace(" ", "T")
        val core = if (s.length >= 19) s.take(19) else s
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .parse(core)?.time
    } catch (_: Exception) { null }

    /** Whole days remaining (ceil). Negative means expired. Null = no expiry date. */
    fun daysLeft(iso: String): Int? {
        if (iso.isBlank()) return null
        val t = parse(iso) ?: return null
        return ceil((t - System.currentTimeMillis()) / 86_400_000.0).toInt()
    }

    fun isExpired(iso: String): Boolean {
        val d = daysLeft(iso) ?: return false
        return d < 0
    }

    private val months = listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")

    fun jalali(iso: String): String {
        val t = parse(iso) ?: return ""
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = t }
        val (jy, jm, jd) = toJalali(cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
        return "$jd ${months[jm - 1]} $jy".fa()
    }

    private fun toJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd + gdm[gm - 1]
        var jy = -1595 + 33 * (days / 12053)
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) { jy += (days - 1) / 365; days = (days - 1) % 365 }
        val jm: Int; val jd: Int
        if (days < 186) { jm = 1 + days / 31; jd = 1 + days % 31 } else { jm = 7 + (days - 186) / 30; jd = 1 + (days - 186) % 30 }
        return Triple(jy, jm, jd)
    }
}

fun maskKey(k: String): String {
    val parts = k.split('-')
    return if (parts.size >= 3) parts.mapIndexed { i, p -> if (i == 0 || i == parts.lastIndex) p else "••••" }.joinToString("-") else "••••"
}
