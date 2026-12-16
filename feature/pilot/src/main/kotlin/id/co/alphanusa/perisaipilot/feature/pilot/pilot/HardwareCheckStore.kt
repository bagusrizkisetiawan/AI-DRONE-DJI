package id.co.alphanusa.perisaipilot.feature.pilot.pilot

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import id.co.alphanusa.perisaipilot.core.drone.hardware.ForwardCheck
import javax.inject.Inject

/**
 * Hasil Cek Perangkat, disimpan di ponsel. Tahap berikutnya (operator ikut mengemudi,
 * mode kejar) membaca hasil ini. Null = belum dicek. Ulangi cek kalau ganti drone atau RC.
 */
class HardwareCheckStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("hardware_check", Context.MODE_PRIVATE)

    /** Stik RC terbaca saat Virtual Stick menyala. */
    var sticksReadable: Boolean?
        get() = if (prefs.contains(KEY_STICKS)) prefs.getBoolean(KEY_STICKS, false) else null
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_STICKS) else putBoolean(KEY_STICKS, value) }.apply()
        }

    /** Hasil tes arah maju di DJI Simulator. INCONCLUSIVE tidak pernah disimpan. */
    var forwardCheck: ForwardCheck?
        get() = prefs.getString(KEY_FORWARD, null)?.let { name -> ForwardCheck.entries.firstOrNull { it.name == name } }
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_FORWARD) else putString(KEY_FORWARD, value.name) }.apply()
        }

    private companion object {
        const val KEY_STICKS = "sticks_readable"
        const val KEY_FORWARD = "forward_check"
    }
}
