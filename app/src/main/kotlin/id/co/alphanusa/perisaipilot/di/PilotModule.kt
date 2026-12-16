package id.co.alphanusa.perisaipilot.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.co.alphanusa.perisaipilot.core.drone.DroneHub
import id.co.alphanusa.perisaipilot.core.model.DroneModeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/** Wiring PERISAI PILOT: satu DroneHub per proses, hidup selama aplikasi. */
@Module
@InstallIn(SingletonComponent::class)
object PilotModule {
    @Provides
    @Singleton
    fun provideDroneHub(@ApplicationContext context: Context): DroneHub =
        DroneHub(context, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    @Provides
    fun provideDroneModeController(hub: DroneHub): DroneModeController = hub
}
