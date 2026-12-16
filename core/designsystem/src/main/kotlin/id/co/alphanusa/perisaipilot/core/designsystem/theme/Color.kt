package id.co.alphanusa.perisaipilot.core.designsystem.theme

import androidx.compose.ui.graphics.Color

// ── Palet PERISAI (identik di BWC, POC, dan TAB) ─────────────────────────────
// Sebelumnya `var` di ketiga app — tidak pernah ditugasi ulang di mana pun
// (terverifikasi grep), jadi dijadikan `val`: state global yang bisa ditulis
// siapa saja bukan sesuatu yang ingin dibagi tiga aplikasi.
val backgroundColor = Color(0xFF070C28)
val backgroudOverlay = Color(0xFF041F44)
val colorPrimary = Color(0xFF02D8FA)
val successColor = Color(0xFF25FF84)
val bgSuccessColor = Color(0x3300E676)
val warningColor = Color(0xFFFFA000)
val bgWarningColor = Color(0x33FFA000)
val dangerColor = Color(0xFFFF5252)
val bgDangerColor = Color(0x33FF5252)
