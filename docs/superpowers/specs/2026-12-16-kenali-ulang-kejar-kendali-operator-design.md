# Rancangan: Kenali Ulang Target, Mode Kejar, dan Operator Tetap Mengemudi

Tanggal: 16 Desember 2026
Status: disetujui 16 Desember 2026. Diperbarui 17 Desember 2026: nomor tetap untuk semua orang (§5.1a)
Berlaku untuk: mode **AI LAPTOP** (Python + YOLO di laptop, aplikasi PERISAI PILOT di HP)

---

## 1. Maksud dan alasannya

Permintaan dari pemilik proyek, dalam kata-katanya sendiri:

1. AI tetap bisa men-*tracking* orang yang dikunci **walau orang itu menghilang dari frame lalu muncul lagi**.
2. Kalau orangnya **lari atau berpindah cepat**, drone **ikut mengejar lebih cepat**.
3. Selama AI sedang tracking, drone **tetap bisa dikendalikan operator**, karena AI bisa saja mau menabrak sesuatu.
4. AI **mengenali dan mengingat orang**, supaya nomor di kotak orang **tidak berubah-ubah**. *(Permintaan 17 Desember. Pemilik memilih nomor tetap untuk semua orang yang terlihat, bukan hanya untuk target.)*

Alasannya (bacaan kami, bukan kata pemilik): supaya drone bisa dipakai mengikuti satu orang dalam situasi nyata. Saat ini drone hanya cocok untuk demo orang berjalan pelan di tengah layar. Satu ketukan operator di awal harus cukup, dan operator tetap menjadi pengaman terakhir.

### Kondisi sekarang

- **Tracker hanya mengingat posisi kotak**, tidak mengingat rupa orang (`ai_laptop/perisai_ai/tracker.py`, `IouTracker`). Orang yang hilang lebih dari 2 detik dihapus. Kalau ia muncul lagi, ia mendapat nomor baru. Saat uji dengan drone asli, nomornya naik sampai #90.
- **Kunci menempel ke nomor** (`follow.py`, `FollowBrain.locked_id`). Begitu nomornya berganti, status menjadi TARGET HILANG dan operator harus mengetuk ulang.
- **Kontrolnya hanya proporsional terhadap posisi saat ini.** AI tidak memperkirakan gerak orang, padahal video sampai ke laptop dengan jeda yang belum pernah diukur. Bawaannya drone hanya berputar (30°/s). Maju bawaannya mati, dan maksimal 1 m/s (pengaturan 0,3–3 m/s). Batas keras aplikasi: mendatar 3 m/s, putar 60°/s (`StickLimits.PROTOTYPE`).
- **Saat Virtual Stick aktif, stik RC tidak menggerakkan drone.** Alasan DJI mencabut kendali dari aplikasi (`FlightControlAuthorityChangeReason`) hanya: `RC_SWITCH` (saklar mode), `RC_PAUSE_STOP` (tombol pause), `RC_ONE_KEY_GO_HOME`, baterai, `RC_LOST`, `NEAR_BOUNDARY`, dan lain-lain. **Tidak ada alasan "stik digerakkan".** Komentar di `PilotViewModel` ("stik RC digerakkan → AI berhenti") kemungkinan besar keliru. Satu-satunya cara operator mengambil alih sekarang adalah STOP di aplikasi, saklar mode, atau tombol pause/RTH. Semuanya mematikan AI sepenuhnya.
- **SDK DJI bisa membaca posisi stik RC**: `RemoteControllerKey.KeyStickLeftHorizontal`, `KeyStickLeftVertical`, `KeyStickRightHorizontal`, `KeyStickRightVertical` (Integer), ditambah `KeyPauseButtonDown`, `KeyGoHomeButtonDown`, dan `KeyFlightModeSwitchState`. Ini sudah dicek di `dji-sdk-v5-aircraft-provided-5.16.0.jar`. **Belum dicek** apakah nilainya tetap terkirim saat Virtual Stick aktif di Mini 3.
- **DJI Mini 3 hanya punya sensor ke bawah**, tanpa penghindar rintangan di depan atau samping. Arah maju Virtual Stick (`roll` = maju di kerangka BODY) **belum diverifikasi** di drone asli.
- Ultralytics 8.4.237 yang terpasang punya tracker **BoT-SORT** dengan kompensasi gerak kamera (`gmc_method: sparseOptFlow`), serta pengenal rupa orang (ReID) dengan model khusus `yolo26{n,s,m,l,x}-reid.onnx`. Model itu diunduh otomatis sebagai aset Ultralytics dan butuh `onnxruntime`. **Keduanya belum terpasang.**
- Orang di simulasi hanya berjalan 0,4–1,3 m/s, berbelok acak, dan punya `shirtColor` (`SimWorld.kt`). Belum ada orang yang berlari, dan belum ada warna celana.

---

## 2. Sasaran, bukan sasaran, dan anti-sasaran

### Sasaran
1. **Kenali ulang:** orang yang dikunci tetap dikenali setelah keluar frame, tertutup orang lain, atau berpapasan, paling lama **20 detik** sejak terakhir terlihat. Kunci tidak pindah ke orang lain saat dua orang berpapasan.
2. **Mode kejar:** drone bisa mengikuti orang yang berlari sampai **5 m/s** di lapangan terbuka tanpa tertinggal jauh. Caranya dengan memperkirakan gerak orang, bukan sekadar bereaksi.
3. **Operator ikut mengemudi:** selama AI mengikuti, operator bisa memakai stik RC untuk naik/turun, geser kiri/kanan, mengerem/mundur, dan berputar. Sumbu yang disentuh operator **langsung** dikuasai operator, dan AI tidak melawan.
4. Setiap keputusan AI terlihat di HP: siapa target, seberapa yakin, sedang mencari atau mengikuti, dan sumbu mana yang dipegang operator.
5. **Nomor tetap:** setiap orang yang terlihat mendapat nomor yang tetap selama program AI berjalan. Kalau ia keluar layar lalu kembali, nomornya sama. Kalau AI ragu, orang itu diberi nomor baru, bukan nomor orang lain.

### Bukan sasaran (tidak dikerjakan di sini)
- **Pengenalan wajah.** Wajah tidak dipakai sama sekali (lihat §7).
- Fitur baru untuk mode **ML KIT** (AI di HP). Fitur ini hanya untuk mode LAPTOP. Pengendalian operator per sumbu (§5.3) tetap berlaku untuk semua mode, karena letaknya di aplikasi.
- AI mengatur **ketinggian** atau **geser samping**. Kedua sumbu itu tetap milik operator.
- Penghindar rintangan otomatis. Mini 3 tidak punya sensornya, jadi operatorlah penghindarnya.
- Mengikuti lebih dari satu orang, atau menyimpan foto orang.
- Mengingat orang antar-sesi. Setelah program AI berhenti, semua nomor mulai lagi dari 1.

### Anti-sasaran (gagal walaupun secara teknis berjalan)
- Drone **mengejar cepat orang yang salah**.
- Dua kotak yang terlihat bersamaan memakai **nomor yang sama**, atau seseorang memakai **nomor orang lain**.
- AI **melawan stik operator**, atau operator harus menunggu sebelum stiknya berefek.
- Tombol STOP, saklar mode, atau tombol pause menjadi lebih lambat atau tidak andal dibanding sekarang.
- Gambar atau ciri orang tersimpan ke disk atau dikirim ke luar laptop dan HP.

---

## 3. Batasan

- Perangkat uji: **DJI Mini 3** dengan RC bawaannya (jenisnya, RC-N1 atau DJI RC, belum dicatat; tombol pause hanya ada di sebagian RC) dan HP Motorola. Laptop MacBook Air (Apple Silicon, AI jalan di `mps`).
- DJI MSDK 5.16.0, Virtual Stick mode lanjut (BODY + VELOCITY + yaw rate), 10 Hz dari aplikasi ke drone.
- Laptop ↔ HP lewat `adb forward` (kabel atau wireless debugging) atau WiFi yang sama. Laju deteksi terukur 5–14 fps lewat wireless.
- **Aplikasi tetap penentu akhir.** Semua pembatas keselamatan yang sudah ada dipertahankan: watchdog 0,5 dtk, perintah basi = hover, STOP, saklar mode, dan RC_LOST.
- Kunci DJI dan keystore tidak disentuh. Proyek ini bukan repo git.
- Unduhan baru (`onnxruntime`, model `yolo26n-reid.onnx`) **harus diminta izinnya dulu** saat mengerjakan, dengan menyebutkan nama, sumber, dan ukurannya.

---

## 4. Pendekatan yang dipertimbangkan

Pemilik proyek menyerahkan cara pembuatannya kepada kami. Pilihan di bawah adalah keputusan kami, dengan alasannya.

### 4.1 Mengenali ulang orang

| Pendekatan | Kelebihan | Kekurangan |
|---|---|---|
| A. Warna baju dan celana saja (histogram warna badan atas dan bawah) | Tanpa model baru, ringan, mudah dijelaskan | Mudah keliru kalau baju mirip atau cahaya berubah |
| B. Model pengenal orang (ReID) saja | Membedakan orang jauh lebih baik: bentuk badan, pola, aksesori | Perlu unduh model, beban tambahan, sulit dijelaskan ke pemula |
| **C. Gabungan: tracker BoT-SORT + ReID + warna** ✅ | Paling andal. Warna menjadi pemeriksa kedua yang mudah dijelaskan di layar. BoT-SORT memperkirakan gerak dan mengompensasi putaran kamera | Pekerjaan paling banyak, dan butuh dua unduhan |

**Dipilih C.** Pada anti-sasaran pertama (mengejar orang yang salah), dua bukti yang saling memeriksa jauh lebih aman daripada satu.

### 4.2 Operator tetap mengemudi

| Pendekatan | Kelebihan | Kekurangan |
|---|---|---|
| A. Ambil alih penuh saja (kondisi sekarang: saklar mode / pause / STOP → AI mati) | Sudah ada, paling sederhana | Untuk menghindari tiang, operator harus mematikan AI, lalu mengunci dan menyalakan follow lagi |
| **B. Per sumbu: sumbu yang disentuh operator menjadi milik operator** ✅ | Operator bisa naik atau mengerem tanpa mematikan AI. Mirip cara kerja ActiveTrack di aplikasi DJI | Perlu membaca stik RC selama Virtual Stick aktif (belum diverifikasi di Mini 3) |
| C. Penjumlahan: input operator ditambahkan ke perintah AI | Halus | Berbahaya: kalau AI maju 5 m/s dan operator menarik mundur penuh, hasilnya hanya pelan, bukan mundur |

**Dipilih B.** Ambil alih penuh (A) tetap ada sebagai jalan darurat.

### 4.3 Mengejar cepat

| Pendekatan | Kelebihan | Kekurangan |
|---|---|---|
| A. Naikkan batas kecepatan rumus yang sekarang | Sangat sedikit kerja | Drone tetap tertinggal karena jeda video, lalu melewati target dan berayun |
| **B. Perkirakan gerak orang (Kalman) + kendali umpan-maju + perkiraan jarak** ✅ | Drone menyamakan kecepatan orangnya, jadi tidak tertinggal | Perlu mengukur jeda video dan menyetel angka di lapangan |

**Dipilih B.**

---

## 5. Rancangan

### 5.0 Gambaran

```
Kamera ─RTSP─▶ Laptop:  YOLO ─▶ BoT-SORT (nomor sementara, tidak ditampilkan)
                                   │
                                   ▼
                          Galeri Orang (ReID + warna, nomor tetap)  ◀── ketukan operator
                                   │  "ini orang nomor berapa? siapa target?"
                                   ▼
                          Pemburu: IKUTI / CARI / KANDIDAT / HILANG
                                   │
                                   ▼
                          Pengendali: perkiraan gerak → putar + maju
                                   │ WebSocket
                                   ▼
HP: Pengaman (sudah ada) ─▶ PENENGAH STIK (baru) ◀── stik RC operator
                                   │
                                   ▼
                             Virtual Stick ─▶ drone
```

Pekerjaan dibagi menjadi **satu cek awal dan tiga tahap**. Setiap tahap berhenti di titik uji pemilik di drone asli sebelum tahap berikutnya dimulai. *(Keputusan pemilik: bertahap dengan uji drone asli di setiap tahap.)*

| Urutan | Isi | Titik uji pemilik sebelum lanjut |
|---|---|---|
| **Tahap 0: Cek perangkat** | Versi uji kecil (§5.7): menampilkan nilai keempat stik RC selama Virtual Stick menyala, dan tes arah maju di DJI Simulator | Level 0, baling-baling dilepas. Hasilnya: stik terbaca atau tidak, dan arah maju benar atau terbalik |
| **Tahap 1: Kenali ulang target** (§5.1, §5.1a, §5.2) | Galeri Orang (nomor tetap), Memori Target, pemburu, protokol v2 bagian tracks/cmd, tampilan | Level 1: putar saja, orang keluar frame lalu kembali (nomornya sama), dua orang berpapasan |
| **Tahap 2: Operator ikut mengemudi** (§5.3) | Penengah Stik, baris sumbu di HUD, joystick layar di simulasi | Level 0 lalu Level 1: operator naik, geser, dan mengerem selama follow |
| **Tahap 3: Mode kejar** (§5.4) | Prediksi gerak, rumus baru, Mode Kejar dan syaratnya | Level 2 (maju pelan), lalu Level 3 (kejar 3 m/s, kemudian 5 m/s) |

Kalau Tahap 0 menunjukkan stik **tidak** terbaca saat Virtual Stick menyala, Tahap 2 di LIVE dibatasi seperti di §5.3 (bagian terakhir), dan Mode Kejar hanya untuk simulasi. Sebelum Tahap 2 dimulai, pemilik diberi tahu dan diminta memutuskan apakah tetap lanjut.

Urutan ini disengaja. Mengejar cepat baru boleh dikerjakan setelah identitas target andal dan operator bisa menyela.

### 5.1 Tracker dan Memori Target (laptop)

**Tracker sementara.** `IouTracker` diganti BoT-SORT bawaan Ultralytics (`model.track(..., persist=True)` dengan berkas konfigurasi sendiri):
- `gmc_method: sparseOptFlow`, supaya pergeseran gambar akibat drone berputar tidak memutus track.
- `track_buffer` disetel sekitar 2 detik berdasarkan fps nyata.
- Apakah ReID di dalam BoT-SORT ikut dinyalakan, diputuskan pembuat berdasarkan hasil ukur beban dan fps.

Nomor dari BoT-SORT hanya berlaku sebentar dan **tidak ditampilkan**. Nomor di kotak adalah nomor tetap dari Galeri Orang (§5.1a).

**Memori Target** adalah memori milik orang yang sedang dikunci di Galeri Orang (§5.1a). Setiap orang di galeri punya memori dengan isi yang sama, dan semuanya hanya disimpan di RAM:
- **Sidik rupa:** vektor ReID dari `yolo26n-reid.onnx` (lewat kelas `ReID` Ultralytics), disimpan sebagai galeri berisi sampai sekitar 20 sampel terbaru yang berkualitas.
- **Sidik warna:** histogram HSV untuk badan atas (sekitar 20–55% tinggi kotak) dan badan bawah (sekitar 55–95%), plus nama warna dominan untuk ditampilkan, misalnya "baju merah, celana hitam".
- **Sampel baru hanya diambil kalau kualitasnya bagus**: keyakinan YOLO ≥ 0,6, kotak tidak bertumpuk dengan orang lain (IoU < 0,1), tinggi kotak ≥ 8% frame, dan paling banyak 2 sampel per detik. Ini supaya galeri tidak tercemar orang lain saat berpapasan.
- **Penjaga tukar-orang:** setiap sekitar 0,5 detik, kotak yang sedang dikunci dibandingkan dengan galeri. Kalau kemiripannya turun di bawah ambang (pembuat menyetelnya, awalnya sekitar 0,5) selama 3 kali berturut-turut, nomor itu dianggap **bukan target lagi**, dan pemburu pindah ke CARI.
- Kunci dilepas saat operator melepas kunci atau laptop terputus. Memori orangnya tetap di Galeri Orang sampai dilupakan atau program berhenti (§5.1a). **Tidak pernah ditulis ke disk.**

**Skor kecocokan** kandidat = gabungan berbobot dari kemiripan ReID (nilai terbaik terhadap galeri) dan kemiripan warna. Bobot awalnya 0,7 untuk ReID dan 0,3 untuk warna, lalu dikalibrasi pembuat dengan video rekaman (§6).

### 5.1a Nomor tetap untuk semua orang: Galeri Orang (laptop)

*(Ditambahkan 17 Desember atas permintaan pemilik: nomor di kotak tidak boleh berubah-ubah, untuk semua orang.)*

**Galeri Orang** (`perisai_ai/person_gallery.py`) menyimpan satu memori untuk setiap orang yang pernah terlihat. Isi memori dan aturan sampel bagusnya sama dengan §5.1. Galeri memetakan nomor sementara BoT-SORT ke **nomor tetap**.

- **Nomor tetap** dibagikan mulai dari 1 dan terus naik. Nomor tidak pernah dipakai ulang selama program berjalan.
- **Kotak baru** berstatus *belum dikenal* dan berlabel `#?`. Paling lama 1 detik kemudian, AI memutuskan:
  - Kotak dicocokkan dengan orang di galeri yang **sedang tidak terlihat**. Nomor lama dipakai lagi hanya kalau skornya ≥ ambang kuat, selisih dengan calon kedua ≥ margin, dan bertahan 3 frame berturut-turut. Aturan ini sama dengan kunci ulang target (§5.2).
  - Kalau syarat itu tidak terpenuhi dalam 1 detik, termasuk kalau belum ada sampel bagus, kotak mendapat **nomor baru**.
  - Kalau tidak ada orang di galeri yang sedang tidak terlihat, kotak langsung mendapat nomor baru.
  - Prinsipnya: **lebih baik nomor baru daripada nomor orang lain.**
- **Satu nomor hanya untuk satu kotak** pada satu waktu.
- Kotak yang track-nya disambung BoT-SORT tetap memakai nomornya tanpa dinilai ulang.
- **Penjaga tukar-orang** berlaku untuk semua kotak bernomor, dicek bergiliran sekitar setiap 0,5 detik. Kalau gagal 3 kali, kotak kembali *belum dikenal* lalu diputuskan ulang.
- Setelah diputuskan, nomor sebuah kotak hanya bisa berubah kalau kotak itu diakui sebagai **target**: lewat kunci ulang otomatis selama CARI/KANDIDAT, atau saat operator mengetuk kandidat. Kotak itu lalu mengambil nomor target, dan memori nomor lamanya digabung ke memori target.
- **Batas ingatan:** paling banyak 50 orang. Orang yang 10 menit tidak terlihat dilupakan, dan kalau datang lagi ia mendapat nomor baru. Semua dihapus saat program berhenti.
- **Sambungan ke HP putus sebentar:** nomor dan memori tetap disimpan, tapi kunci target tetap dilepas seperti sebelumnya.
- **Beban:** ReID dihitung setiap frame untuk kotak *belum dikenal* (paling lama 1 detik), dan bergiliran sekitar 2 kali per detik untuk kotak bernomor. Kalau deteksi turun di bawah 10 fps, pembuat membatasi jumlah kotak yang dihitung per frame.
- **Keterbatasan:** orang yang jauh atau kecil, ganti jaket, atau terus membelakangi kamera bisa mendapat nomor baru. Ini disengaja: AI tidak menebak.

### 5.2 Pemburu: keadaan target (laptop)

```
          ketuk orang
 KOSONG ─────────────▶ IKUTI ◀────────────────────────────┐
                        │  target tak terlihat > 0,3 dtk   │ cocok kuat & tunggal
                        ▼                                  │ (3 frame berturut)
                       CARI ───────────────────────────────┤
                        │  ada yang mirip tapi ragu        │ operator ketuk kandidat
                        ▼                                  │
                     KANDIDAT ─────────────────────────────┘
                        │  20 dtk tanpa ketemu (dari CARI atau KANDIDAT)
                        ▼
                      HILANG  (hover, kunci tetap dipajang, operator bisa ketuk ulang)
```

- **IKUTI:** perintah dihitung seperti biasa (§5.4).
- **CARI:**
  - Kalau target **keluar lewat tepi kiri atau kanan** layar, drone **berputar ke arah itu** dengan setengah batas putar, paling lama 2 detik (perkiraan pertama sekitar 30–60° putaran). Tidak ada maju atau mundur.
  - Kalau target hilang di tengah layar (misalnya tertutup orang lain) atau lewat tepi atas/bawah, drone **hover**.
  - Setiap orang baru di layar dinilai dengan skor kecocokan.
- **Kunci ulang otomatis** hanya kalau ketiganya terpenuhi:
  1. Skor ≥ ambang kuat.
  2. Selisih skornya dengan kandidat kedua ≥ margin. Jadi kalau ada dua orang yang mirip, AI **tidak** memilih sendiri.
  3. Kondisi 1 dan 2 bertahan 3 frame berturut-turut.
  Setelah kunci ulang, kotak itu memakai nomor target, follow langsung lanjut, dan HP menampilkan pesan "Target ditemukan lagi (cocok 87%)".
  Selama CARI dan KANDIDAT, kotak yang sudah bernomor lain pun tetap dinilai terhadap target, supaya target yang sempat diberi nomor baru masih bisa dikenali.
- **KANDIDAT:** ada orang dengan skor di atas ambang lemah, tapi belum memenuhi syarat kunci ulang otomatis. Drone tetap hover. Kotak kandidat ditandai "mirip 72%?" di HP dan di jendela laptop. Operator mengetuknya untuk mengonfirmasi.
- **HILANG:** setelah 20 detik tanpa hasil. **Follow dimatikan otomatis** dan drone hover. Memori Target tetap disimpan sampai operator melepas kunci, jadi orang yang mirip tetap ditandai sebagai KANDIDAT. Kalau Galeri Orang mengenali target kembali (kotaknya memakai nomor target), kotak itu juga ditandai kandidat. Tapi setelah HILANG, AI **tidak pernah mengunci ulang secara otomatis**. Untuk melanjutkan, operator mengetuk kandidat atau orang lain, lalu menekan MULAI FOLLOW lagi. *(Keputusan kami.)*
- Mode kejar (§5.4) **tidak pernah aktif** di luar keadaan IKUTI. Setelah kunci ulang otomatis, kecepatan kejar naik pelan dari nol (dibatasi percepatan), tidak langsung penuh.

Pembuat menyetel ambang kuat, ambang lemah, dan margin dengan video rekaman. Tujuannya: **lebih baik bertanya kepada operator daripada salah orang.**

### 5.3 Penengah Stik: operator ikut mengemudi (HP, berlaku untuk semua mode)

Komponen Kotlin baru yang berdiri di antara otak AI dan adapter drone.

- **Kapan berlaku: selama Virtual Stick menyala, apa pun keadaan AI.** Termasuk saat follow mati, target terkunci tapi follow belum menyala, MENCARI/KANDIDAT/HILANG, laptop terputus, dan video basi. Justru dalam keadaan gagal seperti itulah operator paling butuh stik. *(Keputusan kami.)*
- Penengah Stik punya **putaran sendiri 10 Hz** dan menjadi satu-satunya pengirim ke `drone.send`. Otak AI (`RemotePilot`, `AiPilot`) tidak lagi mengirim langsung, tapi menyerahkan perintah terakhirnya beserta waktunya. Bagian AI diisi perintah itu kalau follow aktif dan perintahnya belum basi. Selain itu bagian AI = 0 (hover). Sumbu milik operator selalu diteruskan. Watchdog adapter (0,5 dtk) tetap ada: kalau putaran ini macet, drone hover.

- **Membaca stik RC** lewat empat `KeyStick*` (didengarkan, bukan ditanya berulang). Nilainya dinormalkan ke −1..1. Pemetaan **Mode 2** (stik kiri = naik/turun + putar, stik kanan = maju/mundur + geser) menjadi bawaan, dan bisa diganti di Pengaturan.
- **Aturan per sumbu.** Ada 4 sumbu: putar, maju, geser, naik.
  - **Naik/turun dan geser kiri/kanan selalu milik operator.** AI tidak pernah mengirim nilai untuk kedua sumbu ini.
  - **Putar dan maju milik AI**, *kecuali* stik sumbu itu digerakkan lebih dari zona mati (10%). Saat itu juga sumbu tersebut menjadi milik operator.
  - Sumbu baru kembali ke AI setelah stiknya **di tengah selama 1,5 detik**. Selama sumbu dipegang operator, nilai AI untuk sumbu itu dibuang, bukan dijumlahkan.
  - **Menarik stik maju ke belakang** (mengerem atau mundur) juga **mematikan Mode Kejar** sampai operator menyalakannya lagi. Follow biasa tetap jalan.
- **Batas operator terpisah dari batas AI:** stik penuh = 5 m/s mendatar, 2 m/s vertikal, dan 60°/s putar, **di semua mode**. Input operator tidak terkena batas AI (3 m/s, atau batas kejar) dan tidak terkena batas percepatan, supaya stiknya langsung terasa. *(Keputusan kami.)*
- **Watchdog tetap berlaku untuk input operator.** Kalau aplikasi macet, drone hover, termasuk saat operator sedang memegang stik. Operator selalu bisa mengambil kendali penuh lewat saklar mode atau tombol pause.
- **Laporan ke laptop:** pesan `status` ditambah `operator: {yaw, forward, right, up}` (true kalau sedang dipegang operator). Pengendali di laptop lalu me-reset bagian yang menumpuk (umpan-maju, penghalus) di sumbu itu, supaya tidak menyentak saat kendali dikembalikan.
- **Tampilan di HP:** baris kecil di HUD, misalnya `PUTAR AI · MAJU OPERATOR · GESER OPERATOR · NAIK OPERATOR`. Sumbu yang sedang dipegang operator diberi warna kuning.
- **Simulasi:** dua joystick kecil di layar, hanya di mode SIMULASI, yang memberi nilai ke Penengah Stik seperti stik RC. Dengan ini perilakunya bisa diuji tanpa drone.
- **Kalau stik ternyata tidak terbaca saat Virtual Stick aktif di Mini 3** (dicek di uji Level 0): Penengah Stik dimatikan untuk mode LIVE, **Mode Kejar tidak bisa dinyalakan di LIVE**, dan operator kembali ke ambil-alih penuh saja. Aplikasi memberi tahu operator dengan jelas.

### 5.4 Pengendali dan Mode Kejar (laptop + HP)

**Perkiraan gerak (laptop).** Filter Kalman kecepatan-konstan pada pusat-x dan tinggi kotak target, ditambah kompensasi putaran drone sendiri (dari perintah putar terakhir atau heading di `status`). Hasilnya:
- Posisi dan ukuran target **diperkirakan maju** sebesar jeda video (diukur, lihat §6). Dengan begitu perintah dihitung untuk posisi orang *sekarang*, bukan posisi beberapa ratus milidetik lalu.
- **Kecepatan sudut target**, dalam °/s relatif terhadap tanah.
- **Perkiraan jarak** dari tinggi kotak, dengan asumsi tinggi orang 1,7 m dan sudut pandang vertikal kamera Mini 3. Angka FOV-nya diambil pembuat dari spesifikasi atau kalibrasi. Juga **laju perubahan jarak**, yaitu seberapa cepat orang menjauh atau mendekat.

**Rumus (laptop):**
- **Putar** = umpan-maju (kecepatan sudut target) + P × galat posisi-x hasil prediksi (zona mati tetap ada).
- **Maju** = umpan-maju (laju menjauhnya target) + P × (jarak − jarak yang diinginkan).
  - Jarak yang diinginkan bawaannya **6 m** dan bisa diatur.
  - Maju dikurangi kalau target belum di tengah, seperti sekarang.
  - Mundur paling cepat separuh maju.
- Semua dibatasi oleh **batas dan percepatan** (§5.4 Batas).

**Follow biasa vs Mode Kejar:**
- **Follow biasa** (bawaan) memakai rumus baru di atas, tapi batasnya tetap seperti sekarang (putar ≤ 60, maju ≤ 3 m/s, dan maju hanya kalau "Izinkan maju / mundur" menyala).
- **Mode Kejar** adalah saklar baru di Pengaturan, di bawah "Izinkan maju / mundur". Saklar ini menaikkan batas maju sampai **Kecepatan kejar maks** (slider 3–6 m/s, bawaan **3 m/s**, dan dinaikkan ke 5 setelah lolos uji).

**Mode Kejar hanya bisa dinyalakan kalau semua ini terpenuhi** (aplikasi memeriksa dan menjelaskan alasannya kalau ditolak):
1. "Izinkan maju / mundur" menyala.
2. Kotak centang **"Arah maju sudah dicek di DJI Simulator"** sudah dicentang operator. Tersimpan per perangkat, dan wajib untuk LIVE.
3. Penengah Stik aktif dan stik RC terbaca (LIVE).
4. Drone terbang dan GPS ≥ 8 satelit (LIVE). Tanpa GPS di dalam ruangan, Mode Kejar ditolak.

**Mode Kejar otomatis turun ke follow biasa** (dengan pesan di HP) kalau:
- keadaan target bukan IKUTI,
- umur video > 0,5 dtk atau deteksi < 8 fps,
- baterai < 30%,
- operator menarik stik maju ke belakang (§5.3).

**Batas jarak (berlaku untuk semua gerak maju/mundur AI, follow biasa maupun kejar).** Selama titik lepas landas tercatat (ada GPS), kalau drone lebih jauh dari **Batas jarak** (bawaan 50 m, slider 20–150 m), maju dan mundur dari AI dipaksa 0, dan AI hanya boleh berputar. Operator tetap bebas menerbangkan drone kembali. Kalau titik lepas landas tidak tercatat (tanpa GPS), follow biasa dengan maju tetap boleh seperti sekarang, tapi Mode Kejar ditolak. *(Keputusan kami.)*

**Batas (HP, lapisan terakhir):**
- **Batas AI** (di Penengah Stik): mendatar 3 m/s di follow biasa, sampai *Kecepatan kejar maks* (≤ 6 m/s) di Mode Kejar, dan putar 60°/s. AI tidak mengirim naik/turun atau geser.
- **Batas operator:** 5 m/s mendatar, 2 m/s vertikal, 60°/s (§5.3).
- **Batas keras adapter drone** (pengaman paling akhir, menggantikan `StickLimits.PROTOTYPE`): 6 m/s mendatar, 2 m/s vertikal, 60°/s putar.
- **Batas percepatan** 2 m/s² hanya berlaku untuk AI saat **menambah** kecepatan maju/mundur, supaya drone tidak menyentak walaupun laptop mengirim lompatan. Mengerem, hover, STOP, dan input operator **tidak** dibatasi percepatannya. *(Keputusan kami.)*

### 5.5 Perubahan protokol (versi 2)

Versi protokol naik dari 1 ke 2. Kedua sisi menolak sambungan dengan versi berbeda, beserta pesan yang jelas.

- **Laptop → HP `cmd`:** `state` bertambah `search` dan `candidate`. Ditambah `chase: bool` (perintah ini memakai batas kejar).
- **Laptop → HP `tracks`:**
  - `id` setiap kotak adalah nomor tetap. Kotak *belum dikenal* dikirim dengan `id` negatif sementara dan `pending: true`.
  - Setiap kotak boleh punya `match` (0–1, kemiripan dengan target).
  - Ditambah `candidate` (nomor kandidat atau null).
  - Ditambah `target: {colors: "baju merah, celana hitam", reacquired: bool}`.
- **HP → laptop `status`:** ditambah `operator: {yaw, forward, right, up}`, `home_dist` (meter), dan `gps` (jumlah satelit).
- **HP → laptop `hello` / `status.limits`:** ditambah `chase`, `maxChase`, `desiredDistance`, `maxRange`, `chaseAllowed`.
- **Konfirmasi kandidat** memakai pesan `lock` yang sudah ada (dengan `id`).

### 5.6 Tampilan

**HP:**
- Kotak memakai nomor tetap. Kotak *belum dikenal* berlabel `#?`.
- Status baru: MENCARI (12 dtk), KANDIDAT?, DITEMUKAN LAGI, MODE KEJAR.
- Kotak kandidat diberi garis putus-putus dengan label "mirip 72%?".
- Di bawah status ada baris ciri target ("baju merah, celana hitam").
- Baris sumbu operator (§5.3).
- Pengaturan baru: Mode Kejar, Kecepatan kejar maks, Jarak yang diinginkan, Batas jarak, "Arah maju sudah dicek", dan Mode stik RC.

**Jendela laptop:** sama dengan HP, ditambah garis prediksi (ke mana AI memperkirakan orangnya bergerak). Baris status Terminal ditambah `cari=…`, `cocok=…`, dan `ingat=…` (jumlah orang di Galeri Orang).

**Dokumentasi:** halaman Perhitungan AI, Alur Aplikasi ke AI, dan Cara Menjalankan diperbarui setelah setiap tahap selesai.

### 5.7 Tahap 0: versi uji kecil "Cek Perangkat"

Panel baru di Pengaturan, hanya untuk mode LIVE, berisi dua bagian:

- **Stik RC:** empat batang yang menunjukkan nilai `KeyStick*` secara langsung, ditambah status Virtual Stick (menyala/mati) dan tanda "terakhir berubah 0,2 dtk lalu". Operator menyalakan Virtual Stick (baling-baling dilepas), menggerakkan keempat stik, lalu melihat apakah batangnya ikut bergerak. Aplikasi mencatat hasilnya ("stik terbaca saat Virtual Stick: ya/tidak") per perangkat, dan Tahap 2 serta 3 memakai catatan ini.
- **Tes arah maju:** hanya bisa dijalankan kalau DJI Simulator menyala. Aplikasi mengirim maju +0,5 m/s selama 2 detik, lalu membaca kecepatan drone dari telemetri, dan menyimpulkan "maju = depan" atau "terbalik". Hasilnya mengisi otomatis centang "Arah maju sudah dicek" (§5.4). Kalau terbalik, aplikasi menolak menyalakan maju/mundur dan meminta perbaikan dulu.

Tahap 0 tidak mengubah perilaku terbang yang sudah ada.

---

## 6. Cara menguji

**Otomatis (setiap tahap):**
- Python: Galeri Orang (nomor lama dipakai lagi, ragu → nomor baru, satu nomor satu kotak, lupa setelah 10 menit, batas 50 orang), Memori Target (galeri, kualitas sampel, penjaga tukar-orang), mesin keadaan pemburu (semua transisi, termasuk dua kandidat mirip → KANDIDAT, bukan kunci otomatis), Kalman/prediksi, rumus kejar dan batasnya, serta protokol v2.
- Kotlin: Penengah Stik (pengambilalihan per sumbu, 1,5 dtk kembali, rem mematikan kejar, watchdog tetap jalan), syarat menyalakan Mode Kejar, batas percepatan, dan protokol v2.

**Simulasi:**
- Orang simulasi diberi **warna celana**, dan sebagian kadang **berlari 3–5 m/s**, termasuk keluar dari lapangan pandang lalu kembali.
- Joystick layar untuk Penengah Stik.
- Skenario yang wajib lolos: orang yang bukan target keluar lalu kembali (nomornya sama), target keluar kiri lalu kembali (kunci ulang otomatis), dua orang berpapasan (kunci tidak pindah), dua orang berbaju sama (harus KANDIDAT, bukan otomatis), target berlari 4 m/s selama 20 detik (target tetap di dalam frame, dan jaraknya tidak melebar lebih dari 3 m dari jarak yang diinginkan), dan operator menarik rem saat kejar.

**Video rekaman:**
- Opsi baru `--video berkas.mp4` (diputar pada kecepatan aslinya) supaya ambang ReID dan warna bisa disetel di meja.
- Rekaman diambil dari siaran RTSP drone asli **dengan alat terpisah** (perintah `ffmpeg` yang ditulis di dokumentasi), bukan fitur `pilot_ai.py`. Program AI tetap tidak pernah menyimpan gambar. Orang yang direkam harus sudah setuju (lihat §7). *(Keputusan kami.)*

**Ukur jeda video:**
- Kamera drone diarahkan ke layar laptop yang menampilkan jam milidetik, lalu dibandingkan dengan jam saat frame itu diproses. Hasilnya dipakai sebagai `--latency`.

**Perangkat asli, bertahap:**
Uji dijalankan pemilik di akhir setiap tahap, sesuai tabel di §5.0:
- **Level 0 (baling-baling dilepas):** Tahap 0 (stik terbaca, arah maju) dan awal Tahap 2 (Penengah Stik).
- **Level 1:** kenali ulang dengan putar saja (Tahap 1), lalu operator menyela selama follow (Tahap 2).
- **Level 2 (lapangan terbuka):** follow dengan maju (Tahap 3).
- **Level 3:** Mode Kejar 3 m/s, lalu 5 m/s (Tahap 3).

Untuk setiap titik uji, pembuat menyiapkan APK terbaru, daftar langkah uji singkat, dan apa yang harus diperhatikan.

---

## 7. Privasi dan keselamatan

- **Wajah tidak dipakai.** Dari udara, wajah kecil dan sering membelakangi kamera. Selain itu, data wajah termasuk data biometrik (data pribadi yang bersifat spesifik menurut UU PDP No. 27/2022), yang menuntut perlakuan lebih ketat.
- Ciri yang dipakai (vektor ReID dan histogram warna) disimpan untuk **setiap orang yang terlihat**, tapi hanya di RAM selama program AI berjalan: paling banyak 50 orang, dilupakan 10 menit setelah terakhir terlihat, dan semuanya hilang saat program berhenti. Ciri ini tidak pernah ditulis ke disk dan tidak dikirim ke luar laptop. HP hanya menerima nomor, kotak, dan keterangan warna target. *(Keputusan pemilik, 17 Desember: nomor tetap untuk semua orang.)*
- Uji dan rekaman hanya dengan orang yang sudah setuju.
- Operator selalu bisa mengambil alih: per sumbu lewat stik, atau penuh lewat saklar mode, tombol pause, atau STOP.

---

## 8. Diserahkan kepada pembuat

- Nilai ambang ReID dan warna, margin, bobot gabungan, dan apakah ReID di dalam BoT-SORT dinyalakan. Semuanya ditetapkan dari hasil ukur.
- Varian model ReID (`n` atau `s`), selama deteksi tetap ≥ 10 fps di laptop uji.
- Cara membagi hitungan ReID antar-kotak per frame (§5.1a), selama deteksi tetap ≥ 10 fps.
- Bentuk tepat filter Kalman dan nilai penguatan (gain) kontrolnya.
- Cara memutar video rekaman (`--video`), cara kerja joystick layar simulasi, dan detail tampilan, selama mengikuti gaya PERISAI yang sudah ada.
- Cara membaca mode stik RC dari SDK kalau tersedia. Kalau tidak, cukup dari Pengaturan.

## 9. Keputusan yang kami ambil (perlu dicek pemilik)

| Keputusan | Nilai |
|---|---|
| Batas waktu mencari target sebelum HILANG | 20 dtk |
| Arah berputar mencari target yang keluar kiri/kanan | Berputar ke arah keluarnya, paling lama 2 dtk, tanpa maju |
| Kunci ulang otomatis | Hanya kalau cocok kuat, tidak ada kandidat kedua yang mirip, dan bertahan 3 frame. Selain itu operator yang memilih |
| Sumbu milik operator | Naik/turun dan geser **selalu** operator. Putar dan maju milik AI kecuali stiknya disentuh |
| Sumbu kembali ke AI | Setelah stik di tengah selama 1,5 dtk |
| Kecepatan kejar | Mulai 3 m/s, naik ke 5 setelah lolos uji, batas keras 6 m/s |
| Jarak ikut | Bawaan 6 m |
| Batas jarak dari titik lepas landas | Bawaan 50 m |
| Syarat Mode Kejar | Arah maju sudah dicek, stik RC terbaca, GPS ≥ 8, sedang terbang |
| Urutan kerja | Tahap 0 cek perangkat → kenali ulang → operator mengemudi → Mode Kejar, dengan uji pemilik di drone asli setelah setiap tahap *(keputusan pemilik)* |
| Setelah HILANG | Follow mati, kandidat tetap ditandai, tidak ada kunci ulang otomatis |
| Kapan stik operator berlaku | Selama Virtual Stick menyala, apa pun keadaan AI |
| Batas operator | 5 m/s mendatar, 2 m/s vertikal, 60°/s, tanpa batas percepatan, di semua mode |
| Batas jarak | Berlaku untuk semua maju/mundur AI kalau ada titik lepas landas. Tanpa GPS: follow biasa boleh, kejar tidak |
| Rekaman video uji | Dengan ffmpeg terpisah, bukan fitur program AI |
| Nomor tetap | Untuk semua orang yang terlihat *(keputusan pemilik)* |
| Kotak baru sebelum dikenali | Berlabel `#?` paling lama 1 dtk, lalu memakai nomor lama (kalau yakin) atau nomor baru |
| Kalau AI ragu siapa orangnya | Nomor baru, bukan nomor orang lain |
| Lama mengingat orang | Selama program berjalan. Dilupakan 10 menit setelah terakhir terlihat, paling banyak 50 orang |
| Sambungan HP putus sebentar | Nomor dan memori tetap disimpan, kunci target dilepas |
