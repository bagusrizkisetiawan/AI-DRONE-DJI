// Kontrak server RTSP + server RTSP lokal (H.264 MediaCodec → RTP) tanpa
// pustaka pihak ketiga. Drone DJI memakai server RTSP bawaan MSDK
// (:core:drone); server lokal di sini melayani mode simulasi dan klien AI
// eksternal yang ingin diuji tanpa drone.
plugins { id("pilot.android.library") }

android { namespace = "id.co.alphanusa.perisaipilot.core.rtsp" }
