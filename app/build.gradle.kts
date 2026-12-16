import java.util.Properties

plugins {
    id("pilot.android.application")
    id("pilot.android.compose")
    id("pilot.android.hilt")
}

// Identitas aplikasi sama dengan PERISAI FLY, karena kunci DJI MSDK terikat ke
// applicationId dan kunci di secrets.properties terdaftar untuk package ini.
// Akibatnya PILOT dan PERISAI FLY tidak bisa terpasang bersamaan di satu
// ponsel: memasang yang satu menggantikan yang lain.
// -PpilotApplicationId=... untuk package lain (butuh kunci DJI sendiri).
val pilotApplicationId = (findProperty("pilotApplicationId") as String?) ?: "id.co.tigabersama.surveillance"

// Kunci DJI: DJI_API_KEY di secrets.properties (akar proyek, tidak masuk git;
// contoh di secrets.properties.example). Nilainya tidak pernah dicetak ke log.
val djiApiKey: String = run {
    val props = Properties()
    rootProject.file("secrets.properties").takeIf { it.isFile }?.inputStream()?.use(props::load)
    props.getProperty("DJI_API_KEY")?.trim().orEmpty().also {
        if (it.isEmpty()) logger.warn("PERISAI PILOT: DJI_API_KEY kosong di secrets.properties. Hanya mode Simulasi yang berguna.")
    }
}

android {
    namespace = "id.co.alphanusa.perisaipilot"
    defaultConfig {
        applicationId = pilotApplicationId
        // Native DJI (dan perangkat RC DJI) hanya arm64-v8a.
        ndk { abiFilters += listOf("arm64-v8a") }
        manifestPlaceholders["DJI_API_KEY"] = djiApiKey
    }

    // Keystore uji DJI MSDK (sama dengan PERISAI FLY), dipakai debug dan rilis.
    // Tanda tangan yang sama membuat APK ini bisa dipasang menimpa PERISAI FLY,
    // dan sebaliknya, tanpa uninstall.
    signingConfigs {
        create("msdk") {
            storeFile = file("msdkkeystore.jks")
            storePassword = "123456"
            keyAlias = "msdkkeystore"
            keyPassword = "123456"
        }
    }

    buildTypes {
        getByName("debug").signingConfig = signingConfigs.getByName("msdk")
        getByName("release").signingConfig = signingConfigs.getByName("msdk")
    }

    packaging {
        jniLibs {
            // WAJIB untuk MSDK (sama seperti PERISAI FLY): Helper.install()
            // menyiapkan native DJI dari BERKAS .so yang diekstrak.
            useLegacyPackaging = true
            // mrtc DJI dan pustaka lain sama-sama membawa libc++_shared.
            pickFirsts += listOf("lib/arm64-v8a/libc++_shared.so", "lib/armeabi-v7a/libc++_shared.so")
            // Daftar doNotStrip dari PERISAI FLY — .so DJI ini rusak bila di-strip.
            keepDebugSymbols += listOf(
                "libconstants.so",
                "libdji_innertools.so",
                "libdjibase.so",
                "libDJICSDKCommon.so",
                "libDJIFlySafeCore-CSDK.so",
                "libdjifs_jni-CSDK.so",
                "libDJIRegister.so",
                "libdjisdk_jni.so",
                "libDJIUpgradeCore.so",
                "libDJIUpgradeJNI.so",
                "libDJIWaypointV2Core-CSDK.so",
                "libdjiwpv2-CSDK.so",
                "libFlightRecordEngine.so",
                "libvideo-framing.so",
                "libwaes.so",
                "libagora-rtsa-sdk.so",
                "libc++.so",
                "libc++_shared.so",
                "libmrtc_28181.so",
                "libmrtc_agora.so",
                "libmrtc_core.so",
                "libmrtc_core_jni.so",
                "libmrtc_data.so",
                "libmrtc_log.so",
                "libmrtc_onvif.so",
                "libmrtc_rtmp.so",
                "libmrtc_rtsp.so",
            ).map { "*/*/$it" }
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:drone"))
    implementation(project(":feature:pilot"))

    implementation(libs.androidx.activity.compose)
}
