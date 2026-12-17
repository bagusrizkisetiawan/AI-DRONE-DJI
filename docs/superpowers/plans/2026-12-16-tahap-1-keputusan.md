# Tahap 1 — Keputusan dan hal yang ditunda

Catatan keputusan yang diambil saat mengerjakan [rencana Tahap 1](2026-12-16-tahap-1-kenali-ulang.md), hasil pemeriksaan akhir, dan temuan kecil yang ditunda. Setiap baris: apa yang diputuskan, alasannya, dan akibatnya kalau keputusan itu keliru.

## Keputusan saat mengerjakan (Ruling)

- Task 1: Ruling: Ultralytics AutoBackend auto-installed onnx 1.23.2 (9.7 MB wheel) + ml_dtypes 0.7.0 (0.7 MB) via pip on first ReID load; not in the owner-approved list — disabled auto-install (YOLO_AUTOINSTALL=false in perisai_ai/__init__.py), listed onnx in requirements.txt, report to owner — cost if wrong: owner objects to the extra ~10 MB package; ONNX loading needs it.
- Task 1: Ruling: colour bands use the inner 70% of box width (SIDE_MARGIN 0.15) to keep background out — not in brief — cost if wrong: very narrow boxes lose colour info sooner.
- Task 1: Ruling: ReidEncoder defaults to device "cpu" (ONNX Runtime CPU provider) — mps not used by ORT here — cost if wrong: slower embeddings; measured in Task 5.
- Task 2: Ruling: kept IouTracker, YoloPersonDetector and test_tracker.py until Task 5 switches pilot_ai.py over (plan said delete in Task 2) — the owner runs pilot_ai.py from this working tree, so every pushed commit must still run — cost if wrong: dead code for 3 more commits.
- Task 3: Ruling: colour score compares against the mean of the person's last 5 colour samples (COLOR_AVERAGE_OF) while ReID uses the best match over all samples — plan named only "score" — cost if wrong: colour match lags slightly after lighting changes.
- Task 3: Ruling: swap guard only samples a numbered box when its score ≥ swap_threshold, so a swapped person never pollutes the old memory — implied by spec §5.1a — cost if wrong: memory grows slower right after a true appearance change.
- Task 4: Ruling: gallery gained a box-side margin (a new box takes an old number only if it beats every other unknown box's score for that number by ≥ margin) — without it two similar people entering together race for one number and list order picks the winner, violating spec §5.2 "dua orang mirip → AI tidak memilih sendiri" and Review Focus 5 — cost if wrong: one more frame of "#?" when two similar people enter together. Test test_two_similar_boxes_do_not_take_same_number RED→GREEN.
- Task 4: Ruling: PersonGallery.pinned = locked number; forget-after-10-min and the 50-person cap skip it — spec §5.2 "Memori tetap ada sampai operator melepas kunci" — cost if wrong: none. Test test_pinned_number_never_forgotten RED→GREEN.
- Task 4: Ruling: swap guard for the target is the gallery's guard (single source); Hunter enters CARI immediately when the gallery strips the target number from its still-visible track. HunterConfig drops swap_*/check_period_s (they live in GalleryConfig) and wanted_ids() is empty in IKUTI (gallery already asks for numbered boxes every 0.5 s) — cost if wrong: none observable; tuning happens in GalleryConfig.
- Task 4: Ruling: while a strong, unambiguous match is building its 3-frame streak, state stays as it was (CARI), not KANDIDAT — plan test expects ["search","search","tracking"] — cost if wrong: none.
- Task 4: Ruling: FollowBrain and its tests kept until Task 5 switches pilot_ai.py (same reason as the Task 2 IouTracker ruling) — cost if wrong: dead code for one commit.
- Task 4: Ruling: Hunter exposes reacquired_score (score at re-lock) for the "Target ditemukan lagi (cocok 87%)" message in spec §5.2 — cost if wrong: none.
- Task 5: Ruling: while the hunter is searching (wanted_ids non-empty) every current BoT-SORT track gets an appearance, instead of translating the hunter's previous-frame labels with track_of — same set in CARI, and it also covers tracks new this frame — cost if wrong: none.
- Task 5: Ruling: added tests/test_link.py (4426 fatal, 4409 not) and tests/test_video.py (file paced at its fps, stops at end) — plan named only protocol tests; both behaviours are new in this task. Found and fixed: the RTSP nobuffer/low_delay options drop the last frame of a file, so they are not set for files.
- Task 5: Ruling: removed detector.py (auto_device moved into person_tracker.py), IouTracker/Detection and test_tracker.py, FollowBrain and FollowConfig.lost_timeout_s/reacquire_hold_s — all unused after the switch. README.md lines 88/101 and docs/model.html still name detector.py: fixed in Task 8 (docs).
- Task 5: Ruling: speed measured without the emulator (app is still protocol 1 until Task 6): bus.jpg (Ultralytics sample, 4 people) panned into 120 frames, every box embedded every frame (worst case CARI): 25.2 fps on Apple M3 (YOLO+BoT-SORT 19 ms, ReID+colour 21 ms, 2.7 people avg, max 3); full pilot_ai.py --video run held 14 fps = the file's 15 fps, ingat=3 stable while panning. Recording deleted. Emulator E2E is in Task 7 — cost if wrong: real RTSP decode adds load not measured here.
- Task 6: Ruling: :core:remote is a plain JVM module — its tests run with `./gradlew :core:remote:test` (plan said :core:remote:testDebugUnitTest, which does not exist; root `testDebugUnitTest` skips it). Verification command for Kotlin is now `./gradlew testDebugUnitTest :core:remote:test spotlessCheck :app:assembleDebug` — cost if wrong: none.
- Task 6: Ruling: PilotStatus/AiPilotState live in AiPilot.kt, not PilotBrain.kt as the plan said — edited there — cost if wrong: none.
- Task 6: Ruling: PendingLock reworked: tapping the candidate shows the target number and expects it; tapping a pending (negative) box accepts any new non-null AI lock different from the previous one — without this the app showed the tapped id for 1.5 s and lost the highlight, since the AI answers with a different number. Tests tapping_pending_box_takes_the_number_the_ai_gives, tapping_candidate_keeps_the_target_number — cost if wrong: a stale AI lock arriving in the 1.5 s window could be taken as the answer.
- Task 6: Ruling: protocolMismatch survives the disconnect that the reject causes, and clears on the next hello with the right version — otherwise the operator never sees why the AI was dropped. Test old_protocol_is_rejected — cost if wrong: none.
- Task 6: Ruling: added labels MENCARI / KANDIDAT? (Warning) to PilotStatus.presentation now so the when stays exhaustive; VideoPane already had an else branch. Task 7 refines them — cost if wrong: none.
- Task 6: Ruling: candidateId/targetDescription/reacquiredAtMs are cleared whenever the shown lock is null; AI's colours text capped at 80 chars — cost if wrong: none.
- Task 7: Ruling: the "cocok NN%" in the re-found notice needs the score on the app side, but the AI only sent `match` while searching. Added `outgoing_matches(hunter, now)` in pilot_ai.py: while DITEMUKAN LAGI shows, the target's box carries `reacquired_score` as its match. Test test_outgoing_matches_carry_reacquired_score — cost if wrong: none (notice falls back to "Target ditemukan lagi").
- Task 7: Ruling: protocolNotice says "AI laptop versi lama" only when the AI's protocol is lower; a newer AI says "Aplikasi lebih lama dari AI laptop … Pasang aplikasi terbaru." The plan's single text would blame the wrong side — cost if wrong: none.
- Task 7: Ruling: on a protocol rejection the disconnect notice shows the protocol message instead of "AI laptop terputus" (the reject closes the link right after the hello, so the generic notice would overwrite it); RemotePanel also shows it in red while the mismatch stands — cost if wrong: none.
- Task 7: Ruling: simulation has 4 people (was 3): #2 and #4 dress alike (blue shirt, khaki trousers) for the KANDIDAT? case; each turn 15% run 3–5 m/s for 2–4 s, 15% stand. Start-screen copy updated. Test everyone_has_pants_and_two_people_dress_alike added — cost if wrong: none.
- Task 7: Ruling: candidate hint line "Ada orang mirip target. Ketuk kotak "mirip" bila itu orangnya." added under the status chip while KANDIDAT? — the plan only had the chip — cost if wrong: none.
- Task 7: Ruling: emulator E2E — what was seen: MENCARI (17 dtk) chip, "Ciri: baju kuning, celana biru" (correct for sim person), search→tracking once with cocok 0.85, search 20 s at cocok ~0.4 → TARGET HILANG with follow off on the phone. Not seen: DITEMUKAN LAGI notice, KANDIDAT? with the twins, and non-target number permanence. Cause: YOLO scores the drawn sim people at 35–60%, below the spec's sample threshold 0.6 (§5.1), so the gallery hardly learns non-targets in the sim (ingat climbed to 29). Kept the spec threshold; these paths are covered by unit tests at each seam (hunter, protocol, RemotePilot, AiStatusText) and go to the owner's Level 1 test with real people — cost if wrong: a sim-only gap, real video gave 81–85% conf.
- Task 7: Ruling: emulator fell back to software GL under memory pressure (5002 MB free < 5120 MB); restarted with `-gpu host`. uiautomator dumps stall the emulator (detection fell to 1–3 fps); untouched it ran 5–12 fps — cost if wrong: none.
- Task 8: Ruling: renumbered perhitungan-ai.html sections (new 3 galeri, 4 cocok, 5 cari; old 3–9 became 6–12) and fixed the one cross-reference ("bagian 8 dan 9"); section 2 retitled "Tracker sederhana (mode ML KIT)" since LAPTOP mode no longer uses the IoU tracker — cost if wrong: none.
- Task 8: Ruling: docs say the ReID model downloads itself on first run — verified in Ultralytics' reid.py (REID_ASSETS → attempt_download_asset), so no manual download step — cost if wrong: a first offline run stops with the documented message.
- Task 8: Ruling: README "Belum terverifikasi" now says AI LAPTOP has connected to a real Mini 3 (video + detection seen earlier this session) but follow was not flown; and that permanent numbers are unproven in the sim because YOLO conf on drawn people is under the 0.6 sample threshold — cost if wrong: none.
- Task 8: Ruling: Step 3 (install on Motorola) and Step 4 (owner's Level 1 test) are the owner's: asked in the final message, not done — cost if wrong: none.

## Temuan saat mengerjakan

- Task 7: Finding (for the owner, not fixed): below ~3 fps the gallery cannot collect 3 frames inside its 1 s pending window, so people get new numbers. Spec fixes both values; at the user's earlier wireless-adb rate (5 fps) it still works — cost if wrong: number churn on a very slow link.

## Pemeriksaan akhir

- Final review: reviewer subagent (opus) on 1e2e025..bc029d1 — With fixes: 2 Critical, 1 Important, 10 Minor.
- Final: fixed C1 gallery hands pinned number to a new box past a visible numbered look-alike — test_person_gallery.test_pinned_number_is_left_to_the_hunter + test_hunter.test_visible_lookalike_blocks_gallery_shortcut RED→GREEN, suite 69/69 (python), Kotlin green.
- Final: fixed C2 look-alike seen alongside the target auto-relocks during a crossing — test_hunter.test_person_seen_with_target_never_takes_the_lock RED→GREEN, suite 69/69; test_auto_relock_needs_three_frames_and_margin rewritten so the re-found box appears only after the target left; test_no_auto_relock_after_lost now expects the look-alike to keep a pending label and become a candidate, then take number 1 only on the operator's tap.
- Final: Ruling: I1 (sim scenarios not all seen; thresholds unchecked on real ReID scores) — cannot be closed in this session: needs a recording of consenting real people; handed to the owner as a bench step (--video on a short recording, read cocok=) before/with the yaw-only Level 1 test; C1/C2 fixes make a wrong auto-relock need an unseen look-alike above 0.75 with a 0.15 margin — cost if wrong: number churn or a candidate prompt more often than expected in the field; worst case is a hover, not a wrong forward move (forward stays off indoors).
- Final: Ruling: declined "Tahap 2/3 features" — out of scope by the approved stage plan — cost if wrong: none.
- Final: Ruling: declined "threshold values" — spec leaves them to calibration; covered by I1 ruling — cost if wrong: see I1.
- Final: Ruling: declined "merge on confirm/auto-relock" — spec §5.1a mandates it; the wrong-relock effect is closed by the C2 fix — cost if wrong: none.
- Final: Ruling: declined "app follows AI TRACKING during tap-switch window" — pre-existing, unchanged, ≤1.5 s, operator's own tap — cost if wrong: brief follow of the previous target.
- Final: Ruling: declined "0.3 s IKUTI grace keeps commanding toward the last box" — preserved from FollowBrain; forward is off by default indoors — cost if wrong: ≤0.3 s of yaw toward the last box.
- Final: Ruling: declined "no re-find beyond ~25 m" — follows the spec's sample rule; documented as a limitation — cost if wrong: none.
- Final: Ruling: declined "models download into the working directory" — same as yolo11n.pt; both gitignored — cost if wrong: none.
- Final: Ruling: declined "ML KIT mode unchanged" — spec intent — cost if wrong: none.
- Final: Ruling: declined "laptop U unlock not notifying the app" — pre-existing; the app follows the AI's null lock — cost if wrong: none.
- Final: Ruling: declined "search yaw trusts the AI's 2 s window" — spec puts the rule in the laptop; app still clamps yaw and blocks forward — cost if wrong: a longer search turn at ≤15°/s.

## Ditunda (temuan kecil)

- M1 requirements.txt says ultralytics>=8.3; code needs 8.4.x (local venv has 8.4.237).
- M2 reconnect wipes the numbers of everyone on screen (plan-mandated tracker reset).
- M3 candidate flicker in the ~100 ms before a tap turns a confirm into a plain lock on that person's own number.
- M4 no per-frame ReID cap while searching with many people.
- M5 cocok= shows only while searching, not while tracking.
- M6 in HILANG a box carrying the target number is drawn as TARGET, not as a dashed candidate.
- M7 "Target hilang 20 dtk" notice does not fire when HILANG comes from VIDEO PUTUS.
- M8 a hidden person with an empty memory is left out of the ranking, so a look-alike can take the number of the one with samples.
- M9 onnx + ml_dtypes were auto-installed before YOLO_AUTOINSTALL=false (report to owner).
- M10 stale candidate_id for up to 2 frames while a strong streak builds.
