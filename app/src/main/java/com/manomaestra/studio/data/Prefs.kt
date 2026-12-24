package com.manomaestra.studio.data

import android.content.Context
import android.content.SharedPreferences

data class RecordSettings(
    val quality: Int = 1080,
    val fps: Int = 30,
    val mic: Boolean = true,
    val countdown: Boolean = true,
    val discreet: Boolean = false
)

object Prefs {
    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    fun handStyle(context: Context): String = prefs(context).getString("hand", "clasica") ?: "clasica"

    fun setHandStyle(context: Context, id: String) {
        prefs(context).edit().putString("hand", id).apply()
    }

    fun record(context: Context): RecordSettings {
        val p = prefs(context)
        return RecordSettings(
            p.getInt("quality", 1080), p.getInt("fps", 30), p.getBoolean("mic", true),
            p.getBoolean("countdown", true), p.getBoolean("discreet", false)
        )
    }

    fun saveRecord(context: Context, s: RecordSettings) {
        prefs(context).edit()
            .putInt("quality", s.quality)
            .putInt("fps", s.fps)
            .putBoolean("mic", s.mic)
            .putBoolean("countdown", s.countdown)
            .putBoolean("discreet", s.discreet)
            .apply()
    }
}
