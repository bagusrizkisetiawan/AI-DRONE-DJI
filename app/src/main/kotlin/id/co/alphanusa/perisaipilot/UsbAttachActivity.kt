package id.co.alphanusa.perisaipilot

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Penerima USB_ACCESSORY_ATTACHED (RC DJI dicolok). Sama seperti PERISAI FLY:
 * membuka MainActivity lalu selesai — MSDK sendiri yang menangkap accessory.
 */
class UsbAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}
