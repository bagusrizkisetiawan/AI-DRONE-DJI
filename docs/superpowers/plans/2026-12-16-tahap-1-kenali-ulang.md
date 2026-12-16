# Tahap 1: Kenali Ulang Target, Rencana Implementasi

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** AI laptop mengingat rupa dan warna baju/celana orang yang dikunci. Orang itu dicari dan dikunci ulang setelah keluar frame atau tertutup, dan kunci tidak pindah saat dua orang berpapasan. Aplikasi menampilkan keadaan MENCARI, KANDIDAT, dan DITEMUKAN LAGI.

**Architecture:**
- **Laptop:**
  - `IouTracker` diganti BoT-SORT bawaan Ultralytics (`YoloPersonTracker`).
  - Identitas dipegang `TargetMemory` (galeri vektor ReID dari `yolo26n-reid.onnx`, ditambah histogram warna badan atas/bawah).
  - Mesin keadaan `Hunter` (IKUTI/CARI/KANDIDAT/HILANG) menggantikan `FollowBrain`.
- **Protokol:** naik ke versi 2.
- **Aplikasi:** `RemotePilot` memetakan keadaan baru ke `PilotStatus` dan menampilkannya. Simulasi diberi warna celana dan orang yang kadang berlari.

**Tech Stack:** Python 3.13, Ultralytics 8.4.237 (BoT-SORT, `ReID`), onnxruntime, OpenCV, NumPy, unittest. Di aplikasi: Kotlin, Compose, kotlinx.serialization JSON (sudah dipakai `RemoteProtocol`), JUnit4.

**Spec:** `docs/superpowers/specs/2026-12-16-kenali-ulang-kejar-kendali-operator-design.md` (§5.1, §5.2, §5.5, §5.6, §6, §7)

**Prasyarat:** Tahap 0 selesai, dan pemilik sudah melaporkan hasil uji Level 0.

## Global Constraints

- Proyek ini **bukan repo git**. Tidak ada langkah commit. Setiap tugas diakhiri dengan verifikasi.
- **Unduhan baru (`onnxruntime`, `yolo26n-reid.onnx`) wajib minta izin pemilik dulu**, lengkap dengan nama, sumber, dan ukurannya.
- **Wajah tidak dipakai.** Ciri orang (vektor ReID dan histogram) hanya ada di RAM selama target terkunci. Tidak pernah ditulis ke disk atau dikirim ke luar laptop dan HP.
- Angka awal dari rancangan, disimpan sebagai konstanta yang bisa disetel:
  - Galeri ≤ 20 sampel, ≤ 2 sampel per detik.
  - Syarat sampel bagus: keyakinan ≥ 0,6, tinggi kotak ≥ 8% frame, IoU dengan orang lain < 0,1, dan kotak tidak menyentuh tepi frame (≤ 1%).
  - Badan atas 20–55% tinggi kotak, badan bawah 55–95%.
  - Bobot skor: ReID 0,7, warna 0,3.
  - Ambang kuat 0,75, ambang lemah 0,55, margin 0,15, konfirmasi 3 frame berturut-turut.
  - Tak terlihat > 0,3 dtk → CARI. Batas mencari 20 dtk → HILANG.
  - Putar cari: setengah batas putar, paling lama 2 dtk, hanya kalau keluar lewat tepi kiri/kanan (tepi = 5%).
  - Penjaga tukar-orang: dicek setiap 0,5 dtk, ambang 0,5, gagal 3 kali → CARI.
- **HILANG:** follow dimatikan aplikasi. Memori tetap ada sampai operator melepas kunci. **Tidak ada kunci ulang otomatis** setelah HILANG, dan kandidat tetap ditandai.
- Mode kejar, Penengah Stik, dan perubahan rumus gerak **bukan** bagian tahap ini. Gerak di keadaan IKUTI tetap memakai `follow_command` yang ada.
- Versi protokol = **2**. Kalau versinya berbeda, aplikasi menutup sambungan dengan kode **4426**, dan program AI berhenti dengan pesan yang jelas.
- Versi 2 di tahap ini hanya berisi field Tahap 1 (`search`, `candidate`, `match`, `target`, `searchLeft`). Field Tahap 2/3 di §5.5 (`chase`, `operator`, `home_dist`, `gps`, batas kejar) ditambahkan di tahapnya sendiri, dan versi dinaikkan lagi saat itu. *(Keputusan pembuat rencana: aplikasi dan AI dari tahap berbeda tidak boleh saling tersambung.)*
- Verifikasi Python (dari `ai_laptop/`): `.venv/bin/python -m unittest discover -s tests -v`. Verifikasi Kotlin: `./gradlew testDebugUnitTest spotlessCheck :app:assembleDebug`.
- **Memasang APK ke HP Motorola harus ditanyakan dulu ke pemilik.**

## Review Focus

1. **Model ReID tidak ada, `onnxruntime` belum terpasang, atau tidak ada internet saat program mulai.** Program berhenti sebelum menyambung ke aplikasi, dengan pesan yang menyebut cara memperbaikinya (kode keluar 2). Program tidak boleh crash di tengah terbang. → `test_appearance.ReidEncoderTest.test_missing_model_raises_clear_error` (Task 1).
2. **Kotak sangat kecil (jauh) atau terpotong tepi frame.** Tidak crash. `color_signature` mengembalikan None untuk daerah < 4×4 px, dan `good_sample` menolak kotak yang menyentuh tepi. → tes di Task 1 dan Task 3.
3. **Operator mengetuk orang lain (bukan kandidat) saat CARI, KANDIDAT, atau HILANG.** Memori lama dibuang dan dibuat memori baru, tidak dicampur. → `test_hunter.test_tap_other_person_starts_new_memory` (Task 4).
4. **Laptop tersambung ulang, atau operator melepas kunci saat CARI.** Semua direset, dan tidak ada kunci ulang otomatis sesudahnya. → `test_hunter.test_unlock_clears_memory_no_relock` (Task 4).
5. **Video basi saat CARI.** Keadaan `stale` didahulukan, jadi tidak ada putar cari. → `test_hunter.test_stale_video_overrides_search` (Task 4).

---

### Task 1: Izin unduhan dan pengenal rupa/warna (`appearance.py`)

**Files:**
- Modify: `ai_laptop/requirements.txt` (tambah `onnxruntime>=1.18`)
- Create: `ai_laptop/perisai_ai/appearance.py`
- Test: `ai_laptop/tests/test_appearance.py`

**Interfaces:**
- Produces:
  - `class ReidUnavailable(RuntimeError)`
  - `class ReidEncoder`, dengan `__init__(self, model: str = "yolo26n-reid.onnx", device: str | None = None)`. Membungkus `ultralytics.trackers.utils.reid.ReID`. Kalau gagal dimuat, keluarkan `ReidUnavailable` dengan pesan yang memuat "pengenal orang" dan nama file model.
    - `embed(self, frame_bgr, boxes: list[Box]) -> list[np.ndarray | None]`. Box ternormalisasi diubah ke xywh piksel. Hasilnya dinormalisasi L2, dan bernilai None kalau kotak < 4×4 px.
  - `@dataclass(frozen=True) class ColorSignature: upper: np.ndarray; lower: np.ndarray; upper_name: str; lower_name: str`
  - `color_signature(frame_bgr, box: Box) -> ColorSignature | None`. Histogram HSV ternormalisasi untuk badan atas (20–55% tinggi kotak) dan bawah (55–95%). None kalau salah satu daerah < 4×4 px.
  - `color_similarity(a: ColorSignature, b: ColorSignature) -> float` dalam rentang 0..1, yaitu rata-rata irisan histogram atas dan bawah.
  - `color_name(hsv_pixels: np.ndarray) -> str`. Nama warna salah satu dari: hitam, putih, abu-abu, merah, oranye, kuning, hijau, biru, ungu, merah muda, coklat.
  - `@dataclass(frozen=True) class Appearance: embedding: np.ndarray | None; colors: ColorSignature | None`

- [ ] **Step 1: Minta izin unduhan ke pemilik.**
  - Cek ukuran wheel `onnxruntime` untuk macOS arm64 / Python 3.13 (dari JSON PyPI).
  - Cek ukuran aset `yolo26n-reid.onnx` (HEAD ke URL rilis aset Ultralytics yang dipakai `attempt_download_asset`).
  - Tanyakan ke pemilik dengan menyebut nama, sumber, dan ukuran. **Tunggu sampai disetujui.**
- [ ] **Step 2: Pasang paket dan unduh model.** Run (dari `ai_laptop/`): `.venv/bin/pip install -r requirements.txt`, lalu `.venv/bin/python -c "from ultralytics.utils.downloads import attempt_download_asset as a; print(a('yolo26n-reid.onnx'))"`. Expected: tercetak path file yang ada.
- [ ] **Step 3: Tulis tes yang gagal.** Gambar sintetis dibuat dengan NumPy: orang = persegi panjang dengan bagian atas merah (BGR 0,0,200) dan bawah hitam (20,20,20) di latar abu-abu.
  - `ColorTest.test_names_red_shirt_black_pants`: `sig.upper_name == "merah"`, `sig.lower_name == "hitam"`.
  - `ColorTest.test_same_person_similar_other_person_not`: sama dengan dirinya > 0,9. Dibanding orang berbaju biru/celana putih < 0,4.
  - `ColorTest.test_tiny_box_returns_none`: kotak 3×3 px → `None`.
  - `ReidEncoderTest.test_missing_model_raises_clear_error`: `ReidEncoder("tidak-ada.onnx")` mengeluarkan `ReidUnavailable`, dan pesannya memuat `"pengenal orang"`.
  - `ReidEncoderTest.test_embed_shapes`: dilewati (`skipUnless`) kalau `yolo26n-reid.onnx` tidak ada. Dua kotak menghasilkan dua vektor dengan norma ≈ 1,0, dan kotak 3×3 px menghasilkan `None`.
- [ ] **Step 4: Jalankan dan pastikan gagal.** Run: `.venv/bin/python -m unittest tests.test_appearance -v`. Expected: FAIL (ImportError).
- [ ] **Step 5: Implementasikan `appearance.py`** sesuai Interfaces.
- [ ] **Step 6: Jalankan lagi.** Run: `.venv/bin/python -m unittest tests.test_appearance -v`. Expected: PASS (5 tes).

---

### Task 2: Tracker BoT-SORT (`YoloPersonTracker`)

**Files:**
- Create: `ai_laptop/perisai_ai/person_tracker.py`
- Create: `ai_laptop/perisai_ai/botsort_perisai.yaml`
- Modify: `ai_laptop/perisai_ai/tracker.py` (hapus `IouTracker`, pertahankan `Box`, `Detection`, `Track`)
- Modify: `ai_laptop/perisai_ai/detector.py` (`auto_device` tetap. Hapus `YoloPersonDetector` kalau sudah tidak dipakai)
- Modify: `ai_laptop/tests/test_tracker.py` (hapus tes `IouTracker`, pertahankan tes `Box`)
- Test: `ai_laptop/tests/test_person_tracker.py`

**Interfaces:**
- Produces:
  - `class YoloPersonTracker`, dengan `__init__(self, model: str, device: str | None, conf: float, imgsz: int, tracker_cfg: str = <path botsort_perisai.yaml>)`.
    - `update(self, frame_bgr, now: float) -> list[Track]` memanggil `model.track(frame, persist=True, tracker=tracker_cfg, classes=[0], conf=..., imgsz=..., device=..., verbose=False)`.
    - `reset(self) -> None` mengosongkan keadaan tracker.
    - `device: str`
  - `tracks_from_result(boxes_xyxyn: list, ids: list | None, confs: list, now: float) -> list[Track]` (fungsi murni). Kotak dengan id `None` dibuang. `Track(id=int(id), box=Box(*xyxyn).clamped(), confidence=conf, last_seen=now, hits=1)`.
  - `botsort_perisai.yaml`: salinan `botsort.yaml` Ultralytics dengan `gmc_method: sparseOptFlow`, `track_buffer: 30` (≈ 2 dtk pada 15 fps, disetel ulang dari fps hasil ukur Task 5), dan `with_reid: False`. Pembuat boleh menyalakan `with_reid` kalau hasil ukur di Task 5 menunjukkan fps tetap ≥ 10.

- [ ] **Step 1: Tulis tes yang gagal.**
  - `test_tracks_from_result_maps_fields`: input 2 kotak dengan id `[7, 9]` → dua Track dengan id 7 dan 9, box dan confidence sesuai, `last_seen == now`.
  - `test_unconfirmed_ids_dropped`: `ids=None` → `[]`. `ids=[3, None]` → satu Track.
  - `test_boxes_clamped`: xyxyn `[-0.1, 0.2, 1.2, 0.9]` → `Box(0, 0.2, 1, 0.9)`.
- [ ] **Step 2: Jalankan dan pastikan gagal.** Run: `.venv/bin/python -m unittest tests.test_person_tracker -v`. Expected: FAIL.
- [ ] **Step 3: Implementasikan `person_tracker.py` dan YAML**, lalu hapus `IouTracker` beserta tesnya.
- [ ] **Step 4: Uji asap dengan model nyata.** Jalankan `YoloPersonTracker("yolo11n.pt", ...)` pada satu frame hitam 640×360. Expected: `[]` tanpa error.
- [ ] **Step 5: Jalankan semua tes.** Run: `.venv/bin/python -m unittest discover -s tests -v`. Expected: PASS. Tes `follow` yang memakai `FollowBrain` boleh gagal sampai Task 4.

---

### Task 3: Memori Target (`target_memory.py`)

**Files:**
- Create: `ai_laptop/perisai_ai/target_memory.py`
- Test: `ai_laptop/tests/test_target_memory.py`

**Interfaces:**
- Consumes: `Appearance`, `ColorSignature`, dan `color_similarity` (Task 1). `Track` dan `Box` (`tracker.py`).
- Produces:
  - `good_sample(track: Track, others: list[Track]) -> bool`, dengan aturan dari Global Constraints.
  - `class TargetMemory`, dengan `__init__(self, max_samples=20, sample_period_s=0.5, w_reid=0.7, w_color=0.3)`. Atribut dan metodenya:
    - `add(self, appearance: Appearance, now: float) -> bool`: False kalau belum lewat `sample_period_s` sejak sampel terakhir. Sampel tertua dibuang kalau galeri penuh.
    - `score(self, appearance: Appearance) -> float | None`:
      - ReID = kosinus terbaik terhadap galeri (dijepit 0..1). Warna = `color_similarity` terhadap rata-rata 5 sidik warna terakhir.
      - Kalau hanya salah satu tersedia, pakai yang ada saja (bobot penuh). Kalau keduanya tidak ada, hasilnya None.
    - `describe(self) -> str | None` menghasilkan `"baju {upper_name}, celana {lower_name}"`, memakai nama yang paling sering muncul di galeri.
    - `size: int`

- [ ] **Step 1: Tulis tes yang gagal.**
  - `test_good_sample_rules`: conf 0,5 → False. Tinggi 0,07 → False. IoU 0,2 dengan orang lain → False. `left=0.005` → False. Kotak yang wajar → True.
  - `test_sample_rate_limited`: `add` pada t=0 → True, t=0,2 → False, t=0,6 → True.
  - `test_gallery_capped`: 25 kali `add` berjarak 1 dtk → `size == 20`.
  - `test_score_prefers_same_person`: vektor acak v ditambah derau kecil → skor > 0,8. Vektor ortogonal → skor < 0,4 (warna dibuat sama-sama None).
  - `test_score_color_only_when_no_embedding`: embedding None → skor = `color_similarity`.
  - `test_score_none_when_nothing_comparable`: memori kosong → None.
  - `test_describe_uses_most_common_names`.
- [ ] **Step 2: Jalankan dan pastikan gagal.** Run: `.venv/bin/python -m unittest tests.test_target_memory -v`. Expected: FAIL.
- [ ] **Step 3: Implementasikan `target_memory.py`.**
- [ ] **Step 4: Jalankan lagi.** Run: `.venv/bin/python -m unittest tests.test_target_memory -v`. Expected: PASS.

---

### Task 4: Mesin keadaan `Hunter` (menggantikan `FollowBrain`)

**Files:**
- Create: `ai_laptop/perisai_ai/hunter.py`
- Modify: `ai_laptop/perisai_ai/follow.py` (hapus `FollowBrain`. `FollowConfig`, `follow_command`, dan `pick_target` tetap)
- Modify: `ai_laptop/tests/test_follow.py` (tes `FollowBrain` pindah ke `test_hunter.py`)
- Test: `ai_laptop/tests/test_hunter.py`

**Interfaces:**
- Consumes: `TargetMemory`, `good_sample` (Task 3), `Appearance` (Task 1), `follow_command`, `pick_target`, `FollowConfig` (`follow.py`), dan `Track` (`tracker.py`).
- Produces:
  - `@dataclass(frozen=True) class HunterConfig`, dengan field dan nilai bawaan sesuai Global Constraints:
    - `strong=0.75`, `weak=0.55`, `margin=0.15`, `confirm_frames=3`
    - `unseen_to_search_s=0.3`, `search_timeout_s=20.0`, `search_yaw_s=2.0`, `edge=0.05`
    - `swap_threshold=0.5`, `swap_checks=3`, `check_period_s=0.5`
    - `reacquired_show_s=2.0`
  - `@dataclass(frozen=True) class HunterDecision: state: str; yaw: float; forward: float; search_left_s: float | None`
  - `class Hunter`
    - Konstanta keadaan: `NONE="none"`, `TRACKING="tracking"`, `SEARCH="search"`, `CANDIDATE="candidate"`, `LOST="lost"`, `STALE="stale"`.
    - `__init__(self, follow: FollowConfig | None = None, config: HunterConfig | None = None)`
    - Atribut baca: `follow: FollowConfig`, `tracks: list[Track]`, `locked_id: int | None` (ID terakhir target, tetap terisi selama CARI/KANDIDAT/HILANG), `candidate_id: int | None`, `matches: dict[int, float]`, `memory: TargetMemory | None`
    - `wanted_ids(self, now: float) -> set[int]`: ID terkunci kalau sudah waktunya cek atau ambil sampel. Semua track yang terlihat kalau sedang CARI, KANDIDAT, atau HILANG.
    - `on_frame(self, tracks: list[Track], appearances: dict[int, Appearance], now: float) -> None`
    - `lock(self, track_id: int | None, x: float | None, y: float | None, now: float) -> bool`. Kalau yang diketuk adalah `candidate_id`, memori dipertahankan (konfirmasi) dan keadaan kembali IKUTI. Selain itu dibuat memori baru.
    - `lock_at(self, x: float, y: float, now: float) -> bool`
    - `unlock(self) -> None`: reset penuh.
    - `reacquired(self, now: float) -> bool`: True selama `reacquired_show_s` setelah kunci ulang otomatis.
    - `target_description(self) -> str | None`
    - `decide(self, now: float, video_age_s: float | None) -> HunterDecision`
- Aturan (dari spec §5.2, ditulis di sini karena tes tidak menentukannya sendiri):
  - Urutan pemeriksaan di `decide`:
    1. Tidak ada kunci → NONE.
    2. Video basi (`> follow.stale_video_s`) → STALE.
    3. HILANG → LOST.
    4. KANDIDAT → CANDIDATE.
    5. CARI → SEARCH, dengan yaw = ±0,5·`follow.max_yaw_dps` (tanda sesuai sisi keluarnya) selama ≤ `search_yaw_s` sejak masuk CARI, setelah itu 0.
    6. IKUTI → `follow_command`.
  - `search_left_s` = 20 − (waktu sejak target terakhir terlihat), diisi saat CARI dan KANDIDAT.
  - Sisi keluar ditentukan dari kotak terakhir target: `left < edge` → kiri (yaw negatif), `right > 1 − edge` → kanan (yaw positif), selain itu tidak berputar.
  - Kunci ulang otomatis hanya dari CARI atau KANDIDAT, tidak pernah dari HILANG. Syaratnya: skor terbaik ≥ `strong`, selisih dengan skor kedua ≥ `margin`, dan ID yang sama menang `confirm_frames` frame berturut-turut. Kalau terpenuhi, `locked_id` diganti ke ID baru, keadaan menjadi IKUTI, dan `reacquired` menyala.
  - Kalau ID target yang sama muncul lagi (BoT-SORT menyambung track-nya), keadaan langsung kembali ke IKUTI.

- [ ] **Step 1: Tulis tes yang gagal.** Pakai `Appearance` palsu: vektor satuan, warna None. Track dibuat dengan helper.
  - `test_lock_then_tracking_follows`: setelah kunci dan frame dengan target di cx=0,8, `decide(...).state == "tracking"` dan `yaw > 0`.
  - `test_unseen_goes_search_then_lost_after_20s`: target hilang. Pada t+0,5 → `search`. Pada t+21 → `lost`, dengan yaw 0.
  - `test_search_turns_toward_exit_side`: kotak terakhir `right=0.99`, lalu hilang. Pada t+0,5 → yaw == +0,5·max_yaw. Pada t+2,6 → yaw == 0.
  - `test_no_turn_when_lost_in_middle`: kotak terakhir di tengah → saat CARI, yaw == 0.
  - `test_auto_relock_needs_three_frames_and_margin`: orang baru id=12 dengan vektor yang sama dengan target. Pada frame 1–2 tetap `search`. Pada frame 3 → `tracking`, `locked_id == 12`, `reacquired(now) is True`.
  - `test_two_similar_people_become_candidate_not_relock`: dua orang dengan skor 0,9 dan 0,85 (margin < 0,15) → `candidate`, `candidate_id` = yang 0,9, dan `locked_id` tidak berubah.
  - `test_confirm_candidate_by_tap_keeps_memory`: dalam keadaan `candidate`, `lock(candidate_id, ...)` → `tracking`. `memory.size` sama dengan sebelumnya.
  - `test_tap_other_person_starts_new_memory`: dalam keadaan `search`, ketuk orang lain → memori baru dengan `size` ≤ 1.
  - `test_no_auto_relock_after_lost`: setelah `lost`, orang yang identik muncul 5 frame → keadaan tetap `lost`, dan `candidate_id` terisi.
  - `test_swap_guard_moves_to_search`: ID terkunci tetap terlihat, tapi appearance-nya berganti vektor ortogonal selama 3 pengecekan (berjarak 0,5 dtk) → `search`.
  - `test_unlock_clears_memory_no_relock`: kunci, lalu `unlock()`. Orang identik muncul → `none`, dan `memory is None`.
  - `test_stale_video_overrides_search`: dalam keadaan `search` dengan sisi keluar kanan, `decide(now, video_age_s=5.0)` → `stale`, yaw 0.
  - `test_same_id_returns_immediately`: target hilang 0,5 dtk (CARI), lalu ID yang sama muncul → `tracking`.
  - Tes `FollowBrain` lama yang masih relevan (kunci lewat titik, `pick_target`) dipindahkan dan disesuaikan.
- [ ] **Step 2: Jalankan dan pastikan gagal.** Run: `.venv/bin/python -m unittest tests.test_hunter -v`. Expected: FAIL.
- [ ] **Step 3: Implementasikan `hunter.py`, lalu hapus `FollowBrain`.**
- [ ] **Step 4: Jalankan semua tes.** Run: `.venv/bin/python -m unittest discover -s tests -v`. Expected: PASS (kecuali tes protokol yang diubah di Task 5).

---

### Task 5: Protokol v2 dan pemasangan di `pilot_ai.py` (laptop)

**Files:**
- Modify: `ai_laptop/perisai_ai/protocol.py`
- Modify: `ai_laptop/perisai_ai/link.py` (kode tutup 4426 = fatal)
- Modify: `ai_laptop/perisai_ai/video.py` (pemutaran berkas dengan laju asli)
- Modify: `ai_laptop/pilot_ai.py`
- Test: `ai_laptop/tests/test_protocol.py`

**Interfaces:**
- Consumes: `YoloPersonTracker` (Task 2), `ReidEncoder`, `color_signature`, dan `Appearance` (Task 1), serta `Hunter` dan `HunterDecision` (Task 4).
- Produces (format kabel yang dipakai Task 6):
  - `PROTOCOL = 2`
  - `cmd_message(seq: int, decision: HunterDecision) -> str` menghasilkan `{"type":"cmd","seq","yaw","forward","state"}`, ditambah `"searchLeft": <dtk, 1 desimal>` kalau tidak None.
  - `tracks_message(seq, tracks, locked_id, fps, matches: dict[int, float] | None = None, candidate_id: int | None = None, target: dict | None = None) -> str`
    - Setiap kotak diberi `"match"` (3 desimal) kalau ID-nya ada di `matches`.
    - `"candidate": candidate_id` selalu dikirim (boleh null).
    - `"target": {"colors": str | null, "reacquired": bool}` dikirim kalau `target` tidak None.
  - `link.py`: kode tutup 4426 → `fatal`, dengan pesan `[app] Ditolak aplikasi: versi protokol berbeda. Pastikan aplikasi dan program AI sama-sama versi terbaru.`
  - Kalau `hello` dari aplikasi punya `protocol != 2` → cetak pesan yang sama, lalu keluar dengan kode 2.
  - Opsi CLI baru:
    - `--reid-model` (bawaan `yolo26n-reid.onnx`)
    - `--video BERKAS`: diputar dengan fps aslinya dan mengabaikan pesan `video` dari aplikasi, sama seperti `--rtsp`. Di akhir berkas, video dianggap basi.
  - `LatestFrameReader`: kalau sumbernya berkas lokal, tunggu `1/fps` antar-frame (`CAP_PROP_FPS`, cadangan 15).
- Pesan `_connected` / `_disconnected` dari aplikasi memanggil `hunter.unlock()` dan `tracker.reset()` (menggantikan `brain.unlock()`). Pesan `lock` dan `unlock` diteruskan ke `hunter.lock` / `hunter.unlock`.
- Alur per frame baru di `pilot_ai.py`:
  1. `tracks = tracker.update(frame, now)`
  2. `ids = hunter.wanted_ids(now)`
  3. `appearances` dihitung hanya untuk ID tersebut: `encoder.embed` sekali untuk semua kotaknya, ditambah `color_signature`.
  4. `hunter.on_frame(...)`
  5. `tracks_message(...)` dengan `hunter.matches`, `hunter.candidate_id`, dan `{"colors": hunter.target_description(), "reacquired": hunter.reacquired(now)}`.
- Saat mulai: `ReidUnavailable` → cetak `[ai] model pengenal orang tidak bisa dimuat: <alasan>. Jalankan sekali dengan internet (lihat docs/menjalankan.html).`, lalu keluar dengan kode 2 **sebelum** menyambung ke aplikasi.
- Jendela laptop:
  - Kotak kandidat digambar putus-putus (segmen garis) dengan label `mirip 72%?`.
  - Baris status menampilkan keadaan dan sisa detik CARI.
- Baris Terminal ditambah `cari=<dtk|->` dan `cocok=<skor target|->`.

- [ ] **Step 1: Tulis tes yang gagal** di `test_protocol.py`:
  - `test_hello_protocol_2`
  - `test_cmd_includes_search_left_only_when_set`
  - `test_tracks_include_match_candidate_target`: `match` ada di kotak dengan ID di `matches`, `candidate` null kalau tidak ada, dan `target.colors` serta `target.reacquired` sesuai.
- [ ] **Step 2: Jalankan dan pastikan gagal.** Run: `.venv/bin/python -m unittest tests.test_protocol -v`. Expected: FAIL.
- [ ] **Step 3: Implementasikan protokol, `link.py`, `video.py`, dan `pilot_ai.py`** sesuai Interfaces.
- [ ] **Step 4: Jalankan semua tes Python.** Run: `.venv/bin/python -m unittest discover -s tests -v`. Expected: PASS.
- [ ] **Step 5: Ukur kecepatan.**
  - Rekam 20 dtk siaran RTSP dari emulator (mode SIMULASI) ke berkas di folder scratchpad dengan `ffmpeg -rtsp_transport tcp -i <url> -t 20 -c copy`.
  - Run: `.venv/bin/python pilot_ai.py --app 127.0.0.1 --ws-port 18765 --video <berkas> --token <token> --no-window`.
  - Expected: baris status `deteksi=` ≥ 10 fps saat ada 3 orang dan sedang CARI.
  - Kalau < 10, turunkan frekuensi `embed` untuk ID terkunci (sudah dibatasi 2/dtk) atau pakai `--imgsz 480`. Catat hasilnya.
  - Hapus berkas rekaman setelah selesai.

---

### Task 6: Protokol v2 dan keadaan baru di aplikasi

**Files:**
- Modify: `core/remote/src/main/kotlin/id/co/alphanusa/perisaipilot/core/remote/RemoteProtocol.kt`
- Modify: `core/remote/src/main/kotlin/id/co/alphanusa/perisaipilot/core/remote/RemoteControlServer.kt`
- Modify: `core/remote/src/main/kotlin/id/co/alphanusa/perisaipilot/core/remote/RemotePilot.kt`
- Modify: `core/aipilot/src/main/kotlin/id/co/alphanusa/perisaipilot/core/aipilot/PilotBrain.kt`
- Modify: `core/aipilot/src/main/kotlin/id/co/alphanusa/perisaipilot/core/aipilot/TargetTracker.kt` (`TrackedObject.match`)
- Test: `core/remote/src/test/kotlin/id/co/alphanusa/perisaipilot/core/remote/RemoteProtocolTest.kt`, `RemotePilotTest.kt`

**Interfaces:**
- Consumes: format kabel dari Task 5.
- Produces:
  - `RemoteProtocol.VERSION = 2`. `AiTargetState` bertambah `SEARCH("search")` dan `CANDIDATE("candidate")`.
  - `AiMessage.Command` bertambah `val searchLeftS: Float? = null`.
  - `AiMessage.Tracks` bertambah `val candidateId: Int? = null` dan `val target: RemoteTargetInfo? = null`.
  - `data class RemoteTargetInfo(val colors: String?, val reacquired: Boolean)`
  - `RemoteBox` bertambah `val match: Float? = null`. `TrackedObject` bertambah `val match: Float? = null`.
  - `RemoteLink.reject(code: Int, reason: String)`. `RemoteControlServer.CLOSE_PROTOCOL = 4426`.
  - `RemoteLinkStats` bertambah `val protocolMismatch: Int? = null`, yaitu versi AI yang ditolak.
  - `PilotStatus` bertambah `SEARCHING` dan `CANDIDATE`. `TARGET_LOST` kini berarti HILANG.
  - `AiPilotState` bertambah `searchLeftS: Float? = null`, `candidateId: Int? = null`, `targetDescription: String? = null`, dan `reacquiredAtMs: Long? = null`.
- Aturan `RemotePilot`:
  - `Hello` dengan `protocol != VERSION` → `link.reject(4426, "versi protokol beda: aplikasi 2, AI <n>")`, lalu `protocolMismatch = n`.
  - `decide`:
    - `SEARCH` → `SEARCHING`. Perintahnya `StickCommand(yawRateDps = yaw dijepit ±config.maxYawRateDps)` kalau `followEnabled`, selain itu HOVER. `forwardMps` selalu 0.
    - `CANDIDATE` → `CANDIDATE`, HOVER.
    - `LOST` → `TARGET_LOST`, HOVER.
  - `controlLoop` mematikan `followEnabled` saat status `TARGET_LOST`.
  - `onTracks` mengisi `candidateId`, `targetDescription`, dan `match`. `reacquiredAtMs = now` hanya pada perubahan `reacquired` dari false ke true.
  - `onMessage(Command)` mengisi `searchLeftS`.

- [ ] **Step 1: Tulis tes yang gagal.**
  - `RemoteProtocolTest`:
    - `parses_v2_tracks_with_match_candidate_target`
    - `parses_search_and_candidate_states`
    - `hello_announces_protocol_2`
  - `RemotePilotTest`:
    - `search_sends_yaw_only_when_following`: yaw 40 dengan batas 30 → `StickCommand(yawRateDps = 30f)`, `forwardMps == 0f`.
    - `search_hovers_when_follow_off`
    - `candidate_hovers`
    - `lost_turns_follow_off`: setelah satu siklus, `followEnabled == false`.
    - `old_protocol_is_rejected`: link palsu mencatat `reject(4426, ...)`.
    - `reacquired_sets_timestamp_once`
- [ ] **Step 2: Jalankan dan pastikan gagal.** Run: `./gradlew :core:remote:testDebugUnitTest`. Expected: FAIL.
- [ ] **Step 3: Implementasikan.** `when` di modul lain yang memakai `PilotStatus` harus tetap lengkap. Untuk sementara, tambahkan cabang di `VideoPane.kt` dan `PilotPanels.kt` dengan warna Warning. Labelnya dibuat di Task 7.
- [ ] **Step 4: Jalankan semua tes Kotlin.** Run: `./gradlew testDebugUnitTest`. Expected: PASS.

---

### Task 7: Tampilan aplikasi dan simulasi

**Files:**
- Modify: `feature/pilot/src/main/kotlin/id/co/alphanusa/perisaipilot/feature/pilot/components/PilotPanels.kt`
- Modify: `feature/pilot/src/main/kotlin/id/co/alphanusa/perisaipilot/feature/pilot/components/VideoPane.kt`
- Modify: `feature/pilot/src/main/kotlin/id/co/alphanusa/perisaipilot/feature/pilot/pilot/PilotViewModel.kt`
- Modify: `core/drone/src/main/kotlin/id/co/alphanusa/perisaipilot/core/drone/sim/SimWorld.kt`, `SimRenderer.kt`
- Test: `core/drone/src/test/kotlin/id/co/alphanusa/perisaipilot/core/drone/sim/SimWorldTest.kt`

**Interfaces:**
- Consumes: field baru di `AiPilotState` dan `PilotStatus` (Task 6), serta `RemoteLinkStats.protocolMismatch`.
- Produces (perilaku yang terlihat):
  - Label status:
    - `SEARCHING` → `"MENCARI (${searchLeftS.roundToInt()} dtk)"`, warna Warning.
    - `CANDIDATE` → `"KANDIDAT?"`, Warning.
    - `FOLLOWING` dengan `now - reacquiredAtMs < 2000` → `"DITEMUKAN LAGI"`, Success.
  - Di bawah status: `"Ciri: ${targetDescription}"` kalau tidak null.
  - Overlay video: kotak dengan `id == candidateId` digambar putus-putus berwarna Warning dengan label `"mirip ${(match * 100).toInt()}%?"`. Kotak lain tetap berlabel `#id conf%`.
  - Notifikasi ViewModel:
    - Saat `reacquiredAtMs` berubah: `"Target ditemukan lagi (cocok ${pct}%)"`.
    - Saat `protocolMismatch` terisi: `"AI laptop versi lama (protokol ${n}). Perbarui program AI di laptop."`
    - Saat status berubah ke `TARGET_LOST` dari SEARCHING/CANDIDATE: `"Target hilang 20 dtk. Follow dimatikan, ketuk target lagi"`.
  - `SimPerson` bertambah `pantsColor: Int`, digambar di setengah bawah badan.
  - Pada setiap belokan acak, 15% orang **berlari** 3–5 m/s selama 2–4 dtk.

- [ ] **Step 1: Tulis tes yang gagal** di `SimWorldTest`: `some_people_run_fast`. Dengan seed tetap, simulasikan 120 dtk, lalu pastikan ada orang dengan `speedMps >= 3f` di suatu saat. Tes lama tetap lulus.
- [ ] **Step 2: Jalankan dan pastikan gagal.** Run: `./gradlew :core:drone:testDebugUnitTest --tests '*SimWorldTest*'`. Expected: FAIL.
- [ ] **Step 3: Implementasikan perubahan simulasi dan tampilan.**
- [ ] **Step 4: Verifikasi build.** Run: `./gradlew testDebugUnitTest spotlessCheck :app:assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Uji ujung-ke-ujung di emulator (SIMULASI + LAPTOP).**
  - Persiapan: nyalakan emulator Pixel_7a, pasang APK, buka MASUK SIMULASI, pilih LAPTOP, jalankan `adb forward` untuk 18765 dan 18554, lalu jalankan `pilot_ai.py` dengan `--no-window`.
  - Kunci satu orang, TAKE OFF, MULAI FOLLOW. Turunkan batas putar ke 10 °/s supaya orang yang berlari bisa lolos dari layar.
  - Expected di log dan screenshot HP:
    - `search`
    - `MENCARI (… dtk)`
    - kembali `tracking`, notifikasi "Target ditemukan lagi"
  - Kalau tidak ditemukan dalam 20 dtk: `TARGET HILANG`, follow mati.
  - Dua orang berpapasan → kunci tetap pada orang yang sama (cek warna di baris "Ciri:").
  - Dua orang berbaju sama → `KANDIDAT?`. Mengetuk kandidat → `MENGIKUTI`.
  - Ambil screenshot sebagai bukti.

---

### Task 8: Dokumentasi, APK, dan titik uji pemilik

**Files:**
- Modify: `docs/perhitungan-ai.html` (bagian baru "Memori Target dan skor kecocokan", "Keadaan CARI / KANDIDAT / HILANG")
- Modify: `docs/alur.html` (pesan v2: `match`, `candidate`, `target`, `searchLeft`, keadaan baru, kode 4426)
- Modify: `docs/menjalankan.html` (unduhan sekali, `--reid-model`, `--video`, arti `cari=`/`cocok=`, label baru di HP)
- Modify: `docs/model.html` (model kedua `yolo26n-reid`)
- Modify: `ai_laptop/README.md` (protokol v2)

- [ ] **Step 1: Perbarui dokumentasi** dengan angka dari Global Constraints.
- [ ] **Step 2: Cek tautan dan anchor `docs/*.html`.** Expected: "masalah: tidak ada".
- [ ] **Step 3: Tanya pemilik sebelum memasang APK ke Motorola.** Kalau disetujui: `adb install -r -g ...`. Expected: Success.
- [ ] **Step 4: Serahkan titik uji Level 1 ke pemilik** (putar saja, lapangan terbuka, orang yang sudah setuju):
  1. Orang keluar frame lewat kiri lalu kembali.
  2. Orang bersembunyi di balik orang lain.
  3. Dua orang berpapasan.
  4. Dua orang berbaju mirip.

  Yang dilaporkan: berhasil dikenali ulang atau tidak, berapa kali salah orang, dan angka `cocok=` yang terlihat. **Berhenti di sini.** Rencana Tahap 2 ditulis setelah pemilik melaporkan hasilnya.
