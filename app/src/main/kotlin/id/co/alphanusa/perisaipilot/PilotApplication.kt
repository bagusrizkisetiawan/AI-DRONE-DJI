package id.co.alphanusa.perisaipilot

import android.app.Application
import android.content.Context
import dagger.hilt.android.HiltAndroidApp
import id.co.alphanusa.perisaipilot.core.drone.dji.DjiSdk

@HiltAndroidApp
class PilotApplication : Application() {
    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        // Sama seperti PERISAI FLY: wajib sebelum kelas DJI mana pun dimuat.
        // SDKManager.init() sendiri baru dipanggil saat operator memilih mode LIVE.
        DjiSdk.install(this)
    }
}
