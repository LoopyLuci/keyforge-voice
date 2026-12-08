package io.loopyluci.keyforge.data

import android.content.Context

class VoicePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("keyforge_voice_prefs", Context.MODE_PRIVATE)

    var continuousMode: Boolean = prefs.getBoolean("continuousMode", false)
        set(value) {
            field = value
            prefs.edit().putBoolean("continuousMode", value).apply()
        }

    var saveHistory: Boolean = prefs.getBoolean("saveHistory", true)
        set(value) {
            field = value
            prefs.edit().putBoolean("saveHistory", value).apply()
        }

    var livePartials: Boolean = prefs.getBoolean("livePartials", true)
        set(value) {
            field = value
            prefs.edit().putBoolean("livePartials", value).apply()
        }

    var finalizerPackId: String = prefs.getString("finalizerPackId", "moonshine-tiny-en-int8") ?: "moonshine-tiny-en-int8"
        set(value) {
            field = value
            prefs.edit().putString("finalizerPackId", value).apply()
        }

    fun clearAll() {
        prefs.edit().clear().apply()
    }
}
