pluginManagement {
    // build-logic memuat convention plugin `pilot.*`; di-include agar
    // tersedia sebelum project mana pun dikonfigurasi.
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // DJI MSDK v5 (com.dji:*) dan ML Kit dependensinya ada di sini.
        mavenCentral()
    }
}

rootProject.name = "PerisaiPilot"

include(":app")

// Lapisan inti — lihat README.md bagian "Arsitektur".
include(":core:model")
include(":core:designsystem")
include(":core:aipilot")
include(":core:rtsp")
include(":core:drone")
include(":core:vision")
include(":core:remote")

include(":feature:pilot")
