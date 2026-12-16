# Tahap 0: Cek Perangkat, Rencana Implementasi

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Panel "Cek Perangkat" di aplikasi (mode LIVE). Panel ini menampilkan nilai keempat stik RC selama Virtual Stick menyala, dan menjalankan tes otomatis arah maju di DJI Simulator. Hasil kedua cek disimpan per perangkat.

**Architecture:** Logika murni yang bisa diuji (normalisasi stik, cakupan sumbu, kecepatan badan, penilaian arah maju) ditaruh di `core/drone/.../hardware/`. `DjiPilotDrone` menyediakannya lewat antarmuka baru `HardwareProbe`. Tes arah maju adalah fungsi suspend yang memakai `FlightCommandSink` dan aliran kecepatan, jadi bisa diuji dengan versi palsu. `PilotViewModel` menyimpan hasilnya lewat `HardwareCheckStore` (SharedPreferences), lalu menampilkannya di `HardwareCheckDialog` yang dibuka dari dialog Pengaturan.

**Tech Stack:** Kotlin, Jetpack Compose, Hilt, DJI MSDK 5.16.0 (`KeyManager`, `RemoteControllerKey`, `FlightControllerKey`), JUnit4, kotlinx-coroutines-test.

**Spec:** `docs/superpowers/specs/2026-12-16-kenali-ulang-kejar-kendali-operator-design.md` (§5.0, §5.7, §6)

## Global Constraints

- Proyek ini **bukan repo git**. Tidak ada langkah commit. Setiap tugas diakhiri dengan verifikasi.
- Tahap 0 **tidak mengubah perilaku terbang** yang sudah ada (§5.7). Satu-satunya perubahan perilaku: kalau hasil tes arah maju = TERBALIK, "Izinkan maju / mundur" ditolak di LIVE.
- Kunci DJI, keystore, dan package `id.co.tigabersama.surveillance` tidak disentuh.
- Panel hanya untuk mode LIVE. Di SIMULASI tombolnya tidak tampil.
- Tes arah maju hanya boleh jalan kalau DJI Simulator menyala, Virtual Stick menyala, drone (di simulator) sedang terbang, dan follow mati.
- Tes arah maju: maju **+0,5 m/s selama 2 detik** pada 10 Hz, lalu hover.
- Nilai mentah stik DJI berada di rentang **−660..660** dan dinormalkan ke −1..1.
- Gaya UI mengikuti komponen PERISAI yang sudah ada (`TacticalDialog`, `PerisaiColors`, font Orbitron).
- Verifikasi Kotlin: `./gradlew testDebugUnitTest spotlessCheck :app:assembleDebug` harus lulus.
- **Memasang APK ke HP Motorola harus ditanyakan dulu ke pemilik.**

## Review Focus

1. **RC tidak tersambung atau key DJI mengembalikan null.** Panel menampilkan "RC tidak terhubung", tidak crash, dan tidak mencatat "terbaca". → tes `RcSticksTest.fromRaw_null_axis_is_null` dan `StickCoverageTest.ignores_samples_while_virtual_stick_off`.
2. **Virtual Stick mati atau dialog ditutup di tengah tes arah maju.** Tes berhenti, mengirim HOVER sekali, dan hasilnya TIDAK_JELAS (bukan OK). → tes `ForwardDirectionTestRunnerTest.aborts_and_hovers_when_cancelled`.
3. **Tes arah maju diminta saat follow menyala atau drone di darat.** Ditolak dengan alasan yang jelas, dan tidak ada perintah yang dikirim. → tes `ForwardTestPreconditionsTest`.
4. **Kecepatan sangat kecil atau berisik** (simulator diam, angin). Hasilnya TIDAK_JELAS, bukan OK atau TERBALIK. → tes `ForwardJudgeTest.small_speeds_are_inconclusive`.
5. **Yaw drone ≠ 0** (drone menghadap timur, lalu maju). Kecepatan badan harus tetap positif. → tes `BodyVelocityTest.forward_when_facing_east`.

---

### Task 1: Logika murni cek perangkat

**Files:**
- Create: `core/drone/src/main/kotlin/id/co/alphanusa/perisaipilot/core/drone/hardware/HardwareCheck.kt`
- Test: `core/drone/src/test/kotlin/id/co/alphanusa/perisaipilot/core/drone/hardware/HardwareCheckTest.kt`

**Interfaces:**
- Produces:
  - `data class RcSticks(val leftHorizontal: Float, val leftVertical: Float, val rightHorizontal: Float, val rightVertical: Float, val updatedAtMs: Long)`, dengan `companion fun fromRaw(lh: Int?, lv: Int?, rh: Int?, rv: Int?, nowMs: Long): RcSticks?`. Mengembalikan null kalau salah satu nilai null. Hasil = raw/660, dijepit ke −1..1.
  - `enum class StickAxis { LEFT_HORIZONTAL, LEFT_VERTICAL, RIGHT_HORIZONTAL, RIGHT_VERTICAL }`
  - `class StickCoverage(threshold: Float = 0.5f)`, dengan `fun record(sticks: RcSticks?, virtualStickOn: Boolean)`, `val seen: Set<StickAxis>`, `val allSeen: Boolean`, dan `fun reset()`.
  - `fun bodyForwardMps(velocityNorth: Double, velocityEast: Double, yawDeg: Double): Double`, yaitu vN·cos(yaw) + vE·sin(yaw).
  - `enum class ForwardCheck { OK, REVERSED, INCONCLUSIVE }`, dengan `fun judgeForward(samples: List<Double>, threshold: Double = 0.2): ForwardCheck` (rata-rata sampel di atas +threshold = OK, di bawah −threshold = REVERSED, selain itu INCONCLUSIVE, daftar kosong = INCONCLUSIVE).
  - `fun forwardAllowed(requested: Boolean, live: Boolean, check: ForwardCheck?): Boolean`: false hanya kalau `requested && live && check == ForwardCheck.REVERSED`. Selain itu hasilnya sama dengan `requested`.

- [ ] **Step 1: Tulis tes yang gagal**

```kotlin
class RcSticksTest {
    @Test fun fromRaw_scales_to_unit() {
        val s = RcSticks.fromRaw(660, -330, 0, 990, nowMs = 5)!!
        assertEquals(1f, s.leftHorizontal); assertEquals(-0.5f, s.leftVertical)
        assertEquals(0f, s.rightHorizontal); assertEquals(1f, s.rightVertical) // dijepit
        assertEquals(5L, s.updatedAtMs)
    }
    @Test fun fromRaw_null_axis_is_null() = assertNull(RcSticks.fromRaw(1, null, 0, 0, 0))
}
class StickCoverageTest {
    @Test fun all_axes_seen_only_while_virtual_stick_on() {
        val c = StickCoverage()
        c.record(RcSticks(0.9f, -0.9f, 0.6f, -0.7f, 0), virtualStickOn = true)
        assertTrue(c.allSeen)
    }
    @Test fun ignores_samples_while_virtual_stick_off() {
        val c = StickCoverage()
        c.record(RcSticks(1f, 1f, 1f, 1f, 0), virtualStickOn = false)
        c.record(null, virtualStickOn = true)
        assertTrue(c.seen.isEmpty())
    }
    @Test fun small_moves_do_not_count() {
        val c = StickCoverage(); c.record(RcSticks(0.4f, 0f, 0f, 0f, 0), true); assertTrue(c.seen.isEmpty())
    }
}
class BodyVelocityTest {
    @Test fun forward_when_facing_north() = assertEquals(2.0, bodyForwardMps(2.0, 0.0, 0.0), 1e-6)
    @Test fun forward_when_facing_east() = assertEquals(2.0, bodyForwardMps(0.0, 2.0, 90.0), 1e-6)
    @Test fun backward_when_facing_south_moving_north() = assertEquals(-1.0, bodyForwardMps(1.0, 0.0, 180.0), 1e-6)
}
class ForwardJudgeTest {
    @Test fun positive_is_ok() = assertEquals(ForwardCheck.OK, judgeForward(listOf(0.4, 0.5, 0.45)))
    @Test fun negative_is_reversed() = assertEquals(ForwardCheck.REVERSED, judgeForward(listOf(-0.4, -0.5)))
    @Test fun small_speeds_are_inconclusive() = assertEquals(ForwardCheck.INCONCLUSIVE, judgeForward(listOf(0.1, -0.05, 0.15)))
    @Test fun empty_is_inconclusive() = assertEquals(ForwardCheck.INCONCLUSIVE, judgeForward(emptyList()))
}
class ForwardGuardTest {
    @Test fun reversed_blocks_forward_in_live() = assertFalse(forwardAllowed(true, live = true, check = ForwardCheck.REVERSED))
    @Test fun reversed_ignored_in_simulation() = assertTrue(forwardAllowed(true, live = false, check = ForwardCheck.REVERSED))
    @Test fun unchecked_does_not_block() = assertTrue(forwardAllowed(true, live = true, check = null))
    @Test fun off_stays_off() = assertFalse(forwardAllowed(false, live = true, check = ForwardCheck.OK))
}
```

- [ ] **Step 2: Jalankan dan pastikan gagal.** Run: `./gradlew :core:drone:testDebugUnitTest --tests '*hardware*'`. Expected: FAIL (kompilasi, simbol belum ada).
- [ ] **Step 3: Implementasikan isi `HardwareCheck.kt`** sesuai blok Interfaces.
- [ ] **Step 4: Jalankan lagi.** Run: `./gradlew :core:drone:testDebugUnitTest --tests '*hardware*'`. Expected: PASS.

---

### Task 2: `HardwareProbe` di drone DJI dan runner tes arah maju

**Files:**
- Create: `core/drone/src/main/kotlin/id/co/alphanusa/perisaipilot/core/drone/hardware/ForwardDirectionTest.kt`
- Modify: `core/drone/src/main/kotlin/id/co/alphanusa/perisaipilot/core/drone/PilotDrone.kt` (tambah antarmuka)
- Modify: `core/drone/src/main/kotlin/id/co/alphanusa/perisaipilot/core/drone/dji/DjiPilotDrone.kt`
- Test: `core/drone/src/test/kotlin/id/co/alphanusa/perisaipilot/core/drone/hardware/ForwardDirectionTestRunnerTest.kt`

**Interfaces:**
- Consumes: `RcSticks.fromRaw`, `bodyForwardMps`, `judgeForward`, dan `ForwardCheck` (Task 1). Juga `FlightCommandSink.send(StickCommand)` dan `StickCommand.HOVER` yang sudah ada.
- Produces:
  - Di `PilotDrone.kt`: `interface HardwareProbe { val rcSticks: StateFlow<RcSticks?>; val bodyForwardMps: StateFlow<Double?> }`
  - `data class ForwardTestPreconditions(val vendorSimulatorOn: Boolean, val virtualStickOn: Boolean, val flying: Boolean, val followOn: Boolean)`, dengan `fun refusal(): String?` (null = boleh jalan). Alasan penolakan, persis begini dan diperiksa berurutan:
    - "Nyalakan DJI Simulator dulu"
    - "Nyalakan Virtual Stick dulu"
    - "Lepas landas di simulator dulu"
    - "Matikan AI follow dulu"
  - `suspend fun runForwardDirectionTest(sink: FlightCommandSink, forwardSpeed: StateFlow<Double?>, speedMps: Float = 0.5f, durationMs: Long = 2_000, periodMs: Long = 100): ForwardCheck`. Fungsi ini mengirim `StickCommand(forwardMps = speedMps)` setiap `periodMs`, mengambil sampel `forwardSpeed` pada paruh kedua durasi, lalu **selalu** mengirim `StickCommand.HOVER` di blok `finally` (juga saat dibatalkan). Hasilnya `judgeForward(samples)`.

- [ ] **Step 1: Tulis tes yang gagal** (pakai `runTest` dan sink palsu yang merekam perintah):
  - `sends_forward_then_hover_and_returns_ok`: kecepatan palsu tetap 0,45. Hasil `ForwardCheck.OK`. Perintah terakhir `StickCommand.HOVER`. Semua perintah sebelumnya punya `forwardMps == 0.5f`. Jumlah perintah maju = 20.
  - `returns_reversed_when_speed_negative`: kecepatan −0,45 → `REVERSED`.
  - `aborts_and_hovers_when_cancelled`: job dibatalkan setelah 500 ms (waktu virtual). Perintah terakhir yang terekam = `HOVER`.
  - `ForwardTestPreconditionsTest`: urutan alasan sesuai daftar di atas. Semua syarat terpenuhi → `null`.
- [ ] **Step 2: Jalankan dan pastikan gagal.** Run: `./gradlew :core:drone:testDebugUnitTest --tests '*Forward*'`. Expected: FAIL.
- [ ] **Step 3: Implementasikan `ForwardDirectionTest.kt`** sesuai Interfaces.
- [ ] **Step 4: `DjiPilotDrone` mengimplementasikan `HardwareProbe`:**
  - Dengarkan `RemoteControllerKey.KeyStickLeftHorizontal`, `KeyStickLeftVertical`, `KeyStickRightHorizontal`, dan `KeyStickRightVertical` lewat helper `observe` yang sudah ada.
  - Simpan keempat nilai terakhir. Terbitkan `RcSticks.fromRaw(..., SystemClock.elapsedRealtime())` setiap kali ada yang berubah.
  - `bodyForwardMps` dihitung di listener `KeyAircraftVelocity` yang sudah ada (x = utara, y = timur) bersama yaw dari `KeyAircraftAttitude`.
  - Kalau RC terputus, `rcSticks` diisi `null`.
- [ ] **Step 5: Jalankan semua tes modul.** Run: `./gradlew :core:drone:testDebugUnitTest`. Expected: PASS.

---

### Task 3: Penyimpanan hasil, ViewModel, dan dialog Cek Perangkat

**Files:**
- Create: `feature/pilot/src/main/kotlin/id/co/alphanusa/perisaipilot/feature/pilot/pilot/HardwareCheckStore.kt`
- Create: `feature/pilot/src/main/kotlin/id/co/alphanusa/perisaipilot/feature/pilot/components/HardwareCheckDialog.kt`
- Modify: `feature/pilot/src/main/kotlin/id/co/alphanusa/perisaipilot/feature/pilot/pilot/PilotViewModel.kt`
- Modify: `feature/pilot/src/main/kotlin/id/co/alphanusa/perisaipilot/feature/pilot/components/PilotSettingsDialog.kt` (tombol "CEK PERANGKAT", hanya kalau `hardwareCheckAvailable`)
- Modify: `feature/pilot/src/main/kotlin/id/co/alphanusa/perisaipilot/feature/pilot/pilot/PilotScreen.kt`

**Interfaces:**
- Consumes:
  - `HardwareProbe`, `StickCoverage`, `ForwardTestPreconditions`, `runForwardDirectionTest`, dan `ForwardCheck` (Task 1–2).
  - Dari kode yang sudah ada: `VendorSimulatorControl.vendorSimulatorEnabled`, `drone.virtualStick`, `telemetry.flightStatus in AIRBORNE`, dan `ai.followEnabled`.
- Produces:
  - `class HardwareCheckStore @Inject constructor(@ApplicationContext context: Context)` dengan prefs `"hardware_check"`.
    - `var sticksReadable: Boolean?` (key `sticks_readable`, tidak ada nilainya = null)
    - `var forwardCheck: ForwardCheck?` (key `forward_check`, disimpan sebagai nama enum)
    - Pola penulisannya sama dengan `RemoteAiSettings`.
  - Di `PilotUiState`:
    - `hardwareCheckAvailable: Boolean` (drone adalah `HardwareProbe`)
    - `hardware: HardwareCheckUi`, dengan isi:
      - `sticks: RcSticks?`
      - `virtualStickOn: Boolean`
      - `seenAxes: Set<StickAxis>`
      - `sticksReadable: Boolean?`
      - `forwardCheck: ForwardCheck?`
      - `forwardTestRunning: Boolean`
      - `forwardTestRefusal: String?`
  - Di `PilotViewModel`: `fun startForwardTest()`, `fun cancelForwardTest()`, `fun markSticksUnreadable()`, dan `fun resetHardwareCheck()`.
    - Begitu `StickCoverage.allSeen`, simpan `sticksReadable = true` dan tampilkan notifikasi "Stik RC terbaca saat Virtual Stick menyala".
    - Hasil tes arah maju disimpan, kecuali INCONCLUSIVE (tidak disimpan, beri pesan "Hasil tidak jelas, ulangi").
  - Penjaga di `updateFollowConfig`: kalau `forwardAllowed(config.allowForward, live, forwardCheck)` bernilai false padahal `config.allowForward` true, kirim config dengan `allowForward = false` dan tampilkan "Arah maju terbalik, maju/mundur ditolak. Perbaiki pemetaan dulu". Penjaga yang sama dijalankan sekali saat hasil tes TERBALIK disimpan, kalau maju/mundur sedang menyala.

- [ ] **Step 1: Implementasikan `HardwareCheckStore` dan perubahan `PilotViewModel`** sesuai Interfaces.
  - Kumpulkan `rcSticks` dan `virtualStick` ke `StickCoverage` hanya selama dialog terbuka (`fun setHardwareDialogOpen(open: Boolean)`).
  - Menutup dialog memanggil `cancelForwardTest()`.
- [ ] **Step 2: Implementasikan `HardwareCheckDialog`** (`TacticalDialog`, judul "CEK PERANGKAT"). Isinya:
  - **Bagian STIK RC:**
    - Empat batang horizontal −1..1 berlabel "KIRI ↔", "KIRI ↕", "KANAN ↔", "KANAN ↕". Batang diberi tanda ✓ kalau sumbunya sudah ada di `seenAxes`.
    - Baris "Virtual Stick: MENYALA/MATI" dan "Terakhir berubah X,X dtk lalu".
    - Kalau `sticks == null`, tampilkan "RC tidak terhubung".
    - Baris hasil: "Terbaca ✓" / "Tidak terbaca ✗" / "Belum dicek".
    - Tombol "TANDAI TIDAK TERBACA" dan "ULANGI".
    - Petunjuk: "Lepas baling-baling. Nyalakan Virtual Stick, lalu gerakkan keempat stik sampai mentok."
  - **Bagian ARAH MAJU:**
    - Tombol "TES ARAH MAJU". Kalau `forwardTestRefusal != null`, tombol dinonaktifkan dan alasannya ditampilkan.
    - Hasil: "Maju = depan ✓" / "TERBALIK ✗" / "Belum dites".
    - Petunjuk: "Nyalakan DJI Simulator di Pengaturan, lepas landas (di simulator), matikan follow."
- [ ] **Step 3: Pasang tombol "CEK PERANGKAT"** di `PilotSettingsDialog`, di bawah baris DJI Simulator. Tombol ini membuka dialog lewat `PilotScreen`.
- [ ] **Step 4: Verifikasi build.** Run: `./gradlew testDebugUnitTest spotlessCheck :app:assembleDebug`. Expected: BUILD SUCCESSFUL, dan semua tes lulus (tes lama + tes baru).
- [ ] **Step 5: Cek manual di emulator (mode SIMULASI).** Buka Pengaturan. Tombol "CEK PERANGKAT" **tidak** tampil, dan fitur lama tetap jalan: take off, kunci, follow.

---

### Task 4: Dokumentasi, APK, dan titik uji pemilik

**Files:**
- Modify: `docs/menjalankan.html` (bagian baru "Cek Perangkat (ulangi kalau ganti drone atau RC)")

- [ ] **Step 1: Tambah bagian dokumentasi** dengan langkah Level 0. Isinya:
  1. Lepas baling-baling.
  2. MASUK LIVE, lalu buka Pengaturan → CEK PERANGKAT.
  3. Nyalakan Virtual Stick, gerakkan keempat stik sampai mentok, lalu lihat apakah tanda ✓ muncul.
  4. Nyalakan DJI Simulator, lalu TAKE OFF (di simulator).
  5. Tekan TES ARAH MAJU, lalu catat hasilnya.
  6. Matikan DJI Simulator.

  Sertakan juga arti setiap hasil, dan bahwa hasil "Tidak terbaca" membatasi Tahap 2 dan 3.
- [ ] **Step 2: Cek tautan dokumentasi.** Jalankan skrip pemeriksa tautan yang sama dengan sebelumnya (parser HTML Python atas `docs/*.html`). Expected: "masalah: tidak ada".
- [ ] **Step 3: Tanya pemilik sebelum memasang APK ke Motorola.** Kalau disetujui, jalankan `adb install -r -g app/build/outputs/apk/debug/app-debug.apk` ke perangkat Motorola, lalu buka aplikasinya. Expected: "Success", dan aplikasi terbuka tanpa crash.
- [ ] **Step 4: Serahkan titik uji Level 0 ke pemilik.** Berikan langkah dari Step 1, dan apa yang harus dilaporkan balik: stik terbaca ya/tidak, arah maju OK/TERBALIK. **Berhenti di sini.** Tahap 1 dimulai setelah pemilik melaporkan hasilnya.
