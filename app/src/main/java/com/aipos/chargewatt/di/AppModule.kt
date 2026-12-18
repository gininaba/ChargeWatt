package com.aipos.chargewatt.di

import android.content.Context
import android.os.BatteryManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.aipos.chargewatt.data.drain.AndroidAppUsageSource
import com.aipos.chargewatt.data.drain.AppUsageSource
import com.aipos.chargewatt.data.local.ChargeWattDatabase
import com.aipos.chargewatt.data.local.ChargingSessionDao
import com.aipos.chargewatt.data.meter.AndroidBatteryTelemetrySource
import com.aipos.chargewatt.data.meter.AndroidClockProvider
import com.aipos.chargewatt.data.meter.BatteryTelemetrySource
import com.aipos.chargewatt.data.meter.ClockProvider
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.preferences.UserPreferencesRepository
import com.aipos.chargewatt.data.repository.DefaultMeterRepository
import com.aipos.chargewatt.data.repository.LocalSessionRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.data.repository.SessionRepository
import com.aipos.chargewatt.service.AndroidSpeedAlertNotifier
import com.aipos.chargewatt.service.SpeedAlertNotifier
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppProvidesModule {

    @Provides
    @Singleton
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @Singleton
    fun provideBatteryManager(
        @ApplicationContext context: Context,
    ): BatteryManager = requireNotNull(
        context.getSystemService(BatteryManager::class.java)
    ) { "BatteryManager system service unavailable" }

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create {
        context.preferencesDataStoreFile("chargewatt_preferences")
    }

    @Provides
    @Singleton
    fun provideClockProvider(): ClockProvider = AndroidClockProvider

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): ChargeWattDatabase = Room.databaseBuilder(
        context,
        ChargeWattDatabase::class.java,
        "chargewatt.db",
    )
        .addMigrations(
            ChargeWattDatabase.MIGRATION_1_2,
            ChargeWattDatabase.MIGRATION_2_3,
        )
        .build()

    @Provides
    fun provideChargingSessionDao(database: ChargeWattDatabase): ChargingSessionDao =
        database.chargingSessionDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindsModule {

    @Binds
    @Singleton
    abstract fun bindBatteryTelemetrySource(
        impl: AndroidBatteryTelemetrySource,
    ): BatteryTelemetrySource

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(
        impl: UserPreferencesRepository,
    ): PreferencesRepository

    @Binds
    @Singleton
    abstract fun bindMeterRepository(
        impl: DefaultMeterRepository,
    ): MeterRepository

    @Binds
    @Singleton
    abstract fun bindSessionRepository(
        impl: LocalSessionRepository,
    ): SessionRepository

    @Binds
    @Singleton
    abstract fun bindSpeedAlertNotifier(
        impl: AndroidSpeedAlertNotifier,
    ): SpeedAlertNotifier

    @Binds
    @Singleton
    abstract fun bindAppUsageSource(
        impl: AndroidAppUsageSource,
    ): AppUsageSource
}

