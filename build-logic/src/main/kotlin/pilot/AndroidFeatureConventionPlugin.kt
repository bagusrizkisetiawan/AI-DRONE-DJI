package pilot

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * Modul `:feature:*`: UI + ViewModel. Feature selalu melihat `:core:model`
 * dan `:core:designsystem`; ketergantungan lain (mis. `:core:drone`) ditulis
 * eksplisit di build.gradle.kts modulnya.
 */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("pilot.android.library")
        pluginManager.apply("pilot.android.compose")
        pluginManager.apply("pilot.android.hilt")

        addProjectDeps(":core:model", ":core:designsystem")

        dependencies {
            add("implementation", libs.findLibrary("androidx-hilt-navigation-compose").get())
            add("implementation", libs.findLibrary("androidx-navigation-compose").get())
        }
    }
}
