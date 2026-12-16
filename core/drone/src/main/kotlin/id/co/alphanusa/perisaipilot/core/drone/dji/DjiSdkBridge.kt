package id.co.alphanusa.perisaipilot.core.drone.dji

import android.content.Context
import dji.v5.common.error.IDJIError
import dji.v5.common.register.DJISDKInitEvent
import dji.v5.manager.SDKManager
import dji.v5.manager.interfaces.SDKManagerCallback
import dji.v5.network.DJINetworkManager

/**
 * Satu-satunya tempat SDKManager disentuh. Dipisah dari [DjiSdk] karena kelas
 * ini (dan callback-nya) hanya boleh dimuat SETELAH Helper.install().
 *
 * Alurnya sama dengan MSDKManagerVM di PERISAI FLY: registrasi setelah
 * INITIALIZE_COMPLETE, dan diulang otomatis saat jaringan tersedia kembali
 * (registrasi pertama butuh internet).
 */
internal object DjiSdkBridge {
    @Volatile private var initialized = false

    private val callback = object : SDKManagerCallback {
        override fun onRegisterSuccess() = DjiSdk.onRegistered()

        override fun onRegisterFailure(error: IDJIError?) {
            DjiSdk.onRegisterFailed(error?.description()?.takeIf { it.isNotBlank() } ?: error?.errorCode() ?: "tidak diketahui")
        }

        override fun onProductDisconnect(productId: Int) = DjiSdk.onProductConnection(false)

        override fun onProductConnect(productId: Int) = DjiSdk.onProductConnection(true)

        override fun onProductChanged(productId: Int) = Unit

        override fun onInitProcess(event: DJISDKInitEvent?, totalProcess: Int) {
            if (event == DJISDKInitEvent.INITIALIZE_COMPLETE) {
                initialized = true
                register()
            }
        }

        override fun onDatabaseDownloadProgress(current: Long, total: Long) = Unit
    }

    fun init(context: Context) {
        SDKManager.getInstance().init(context, callback)
        DJINetworkManager.getInstance().addNetworkStatusListener { available ->
            if (initialized && available && !SDKManager.getInstance().isRegistered) {
                DjiSdk.onRetryingRegistration()
                register()
            }
        }
    }

    fun register() = SDKManager.getInstance().registerApp()
}
