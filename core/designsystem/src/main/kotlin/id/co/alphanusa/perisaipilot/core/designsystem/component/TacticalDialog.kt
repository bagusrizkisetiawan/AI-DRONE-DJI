package id.co.alphanusa.perisaipilot.core.designsystem.component

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import id.co.alphanusa.perisaipilot.core.designsystem.R
import id.co.alphanusa.perisaipilot.core.designsystem.theme.colorPrimary

/**
 * Dialog bergaya "taktis" PERISAI yang dipakai bersama BWC, POC, dan TAB:
 * bingkai bergaris cyan (sudut atas 2dp, bawah 10dp), bar cyan 4dp di atas,
 * header berisi judul + tombol tutup, dan [TacticalCorners] di keempat sudut.
 *
 * Urutan gambar sengaja tetap seperti dialog-dialog asalnya: bingkai → bar →
 * header → aksen sudut → [content]. [content] tergambar paling atas dan
 * menata posisinya sendiri (biasanya memberi padding atas agar tidak
 * menimpa header).
 *
 * @param modifier ukuran/margin kotak dialog, mis. `fillMaxWidth().padding(…)`
 *   atau `fillMaxWidth(0.96f).fillMaxHeight(0.96f)`.
 * @param title isi kiri header; [TacticalDialogTitle] untuk judul teks biasa.
 * @param backgroundColor latar di dalam bingkai; default sama dengan [TacticalCard].
 * @param blurRadius blur layar di belakang dialog (Android 12+, blur window
 *   bawaan sistem — ikut mengaburkan video). Haze tidak bisa dipakai di sini
 *   karena dialog berada di window terpisah. `0.dp` = tanpa blur.
 * @param frameModifier modifier tambahan pada bingkai, disisipkan tepat
 *   setelah garisnya — mis. `hazeChild(...)` untuk latar blur.
 * @param headerOnTop gambar header (tombol X) DI ATAS [content]. Wajib bila
 *   [content] bisa di-scroll sampai melewati header, supaya tombol tutup tetap
 *   terlihat dan bisa ditekan.
 */
@Composable
fun TacticalDialog(
    onDismiss: () -> Unit,
    title: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    backgroundColor: Color = TacticalDialogDefaults.BackgroundColor,
    frameModifier: Modifier = Modifier,
    headerOnTop: Boolean = false,
    blurRadius: Dp = TacticalDialogDefaults.BlurRadius,
    content: @Composable BoxScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = properties) {
        BlurBehindWindow(blurRadius)
        Box(modifier) {
            Box(
                modifier = Modifier
                    .then(frameModifier)
                    .fillMaxWidth()
                    .matchParentSize()
                    .background(color = backgroundColor, shape = FrameShape)
                    .padding(20.dp),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(color = colorPrimary, shape = TopBarShape),
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 18.dp)
                    .align(Alignment.TopCenter)
                    .then(if (headerOnTop) Modifier.zIndex(HEADER_Z) else Modifier),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    title()
                    Image(
                        modifier = Modifier
                            .clickable { onDismiss() }
                            .size(24.dp),
                        painter = painterResource(id = R.drawable.outline_close_24),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color.White),
                    )
                }
            }
            TacticalCorners()

            content()
        }
    }
}

/** Judul teks putih di header [TacticalDialog]. */
@Composable
fun TacticalDialogTitle(text: String, fontSize: TextUnit = 12.sp) {
    Text(text = text, fontSize = fontSize, color = Color.White)
}

object TacticalDialogDefaults {
    val BackgroundColor = TacticalCardDefaults.BackgroundColor
    val BlurRadius = TacticalCardDefaults.BlurRadius
}

/** Blur isi layar di belakang window dialog ini. No-op di bawah Android 12. */
@Composable
private fun BlurBehindWindow(radius: Dp) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val px = with(LocalDensity.current) { radius.roundToPx() }
    SideEffect {
        if (px > 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        }
        window.attributes = window.attributes.apply { blurBehindRadius = px }
    }
}

private val FrameShape = RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp, bottomStart = 10.dp, bottomEnd = 10.dp)
private const val HEADER_Z = 2f
private val TopBarShape = RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)
