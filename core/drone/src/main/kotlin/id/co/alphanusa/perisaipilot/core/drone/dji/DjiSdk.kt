package id.co.alphanusa.perisaipilot.core.drone.dji

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.cySdkyc.clx.Helper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Inisialisasi DJI MSDK v5 — alur yang sama dengan PERISAI FLY
 * (SMApplication + MSDKManagerVM), dibungkus supaya :app tidak perlu
 * mengimpor `dji.*`.
 *
 * 1. [install] di Application.attachBaseContext (wajib sebelum kelas DJI mana pun).
 * 2. [init] saat mode LIVE dipilih: SDKManager.init → INITIALIZE_COMPLETE → registerApp().
 *
 * PENTING: objek ini sengaja TIDAK menyentuh tipe `dji.*`. Kelas MSDK baru
 * bisa dimuat setelah Helper.install(); semua pemanggilan SDK ada di
 * [DjiSdkBridge], yang baru dimuat ketika [init] dipanggil.
 *
 * Registrasi memerlukan internet pada pemakaian pertama dan API key DJI yang
 * terdaftar untuk applicationId aplikasi ini.
 */
object DjiSdk {
    sealed interface Status {
        data object NotStarted : Status

        data object Initializing : Status

        data object Registered : Status

        data class Failed(val message: String) : Status

        /** Native DJI tidak bisa dipasang (mis. ABI emulator tidak didukung). */
        data class Unavailable(val message: String) : Status
    }

    private const val TAG = "DjiSdk"

    private val _status = MutableStateFlow<Status>(Status.NotStarted)
    val status: StateFlow<Status> = _status.asStateFlow()

    /** Produk (pesawat) terhubung menurut SDKManagerCallback. */
    private val _productConnected = MutableStateFlow(false)
    val productConnected: StateFlow<Boolean> = _productConnected.asStateFlow()

    @Volatile private var installed = false

    @Volatile private var initStarted = false

    val isRegistered: Boolean get() = _status.value is Status.Registered

    fun install(application: Application) {
        runCatching { Helper.install(application) }
            .onSuccess { installed = true }
            .onFailure {
                Log.e(TAG, "Helper.install gagal", it)
                _status.value = Status.Unavailable(it.message ?: it.javaClass.simpleName)
            }
    }

    fun init(context: Context) {
        if (!installed || initStarted) return
        initStarted = true
        _status.value = Status.Initializing
        val appContext = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            try {
                DjiSdkBridge.init(appContext)
            } catch (t: Throwable) {
                // LinkageError (kelas DJI tidak termuat) juga ditangkap di sini.
                Log.e(TAG, "SDKManager.init gagal", t)
                initStarted = false
                _status.value = Status.Failed(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    /** Coba registrasi ulang (mis. setelah internet tersedia). */
    fun retryRegistration() {
        if (!initStarted || _status.value is Status.Registered) return
        _status.value = Status.Initializing
        try {
            DjiSdkBridge.register()
        } catch (t: Throwable) {
            _status.value = Status.Failed(t.message ?: "registerApp gagal")
        }
    }

    internal fun onRegistered() {
        Log.i(TAG, "Registrasi MSDK berhasil")
        _status.value = Status.Registered
    }

    /** Jaringan kembali tersedia dan registrasi diulang otomatis. */
    internal fun onRetryingRegistration() {
        if (_status.value !is Status.Registered) _status.value = Status.Initializing
    }

    internal fun onRegisterFailed(message: String) {
        Log.w(TAG, "Registrasi MSDK gagal: $message")
        _status.value = Status.Failed(message)
    }

    internal fun onProductConnection(connected: Boolean) {
        _productConnected.value = connected
    }
}
