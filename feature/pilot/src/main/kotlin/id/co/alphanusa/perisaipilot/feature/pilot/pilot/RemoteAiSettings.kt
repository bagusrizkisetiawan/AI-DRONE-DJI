package id.co.alphanusa.perisaipilot.feature.pilot.pilot

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import id.co.alphanusa.perisaipilot.core.remote.RemoteConfig
import javax.inject.Inject

/**
 * Port dan token server AI laptop, disimpan di ponsel supaya perintah Python di
 * laptop tetap berlaku setelah aplikasi ditutup. Token dibuat acak sekali saat
 * pertama dipakai.
 */
class RemoteAiSettings @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("remote_ai", Context.MODE_PRIVATE)

    fun load(): RemoteConfig {
        val token = prefs.getString(KEY_TOKEN, null)?.takeIf(RemoteConfig::isValidToken)
            ?: RemoteConfig.newToken().also { prefs.edit().putString(KEY_TOKEN, it).apply() }
        val port = prefs.getInt(KEY_PORT, RemoteConfig.DEFAULT_PORT).takeIf { it in 1024..65535 } ?: RemoteConfig.DEFAULT_PORT
        return RemoteConfig(port = port, token = token)
    }

    fun save(config: RemoteConfig) {
        prefs.edit().putString(KEY_TOKEN, config.token).putInt(KEY_PORT, config.port).apply()
    }

    private companion object {
        const val KEY_TOKEN = "token"
        const val KEY_PORT = "port"
    }
}
