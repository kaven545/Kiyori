package com.kiyori.integration.ai.weather

import com.kiyori.feature.toolbox.weather.data.WeatherLocationResolver
import com.kiyori.feature.toolbox.weather.data.WeatherRepository
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherHostPolicy
import com.kiyori.feature.toolbox.weather.domain.PressureUnit
import com.kiyori.feature.toolbox.weather.domain.QWeatherConnectivityResult
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspacePort
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspaceState
import com.kiyori.feature.toolbox.weather.domain.WindSpeedUnit
import kotlinx.coroutines.flow.StateFlow

internal class RepositoryWorkspacePort(
    private val owner: WeatherRepository,
) : WeatherWorkspacePort {
    override val workspaceState: StateFlow<WeatherWorkspaceState>
        get() = owner.workspaceState

    override val offlineCities: List<WeatherLocation>
        get() = WeatherLocationResolver.OFFLINE_CITIES

    override fun searchOfflineCities(query: String): List<WeatherLocation> =
        WeatherLocationResolver.searchOfflineCities(query)

    override fun normalizeAndValidateHost(rawHost: String?): String? =
        QWeatherHostPolicy.normalizeAndValidateHost(rawHost)

    override fun recordPermissionResult(granted: Boolean) =
        owner.recordPermissionResult(granted)

    override fun ensureHydrated() =
        owner.ensureHydrated()

    override fun refreshPrimary(force: Boolean) =
        owner.refreshPrimary(force)

    override fun refreshSlot(slotId: String, force: Boolean) =
        owner.refreshSlot(slotId, force)

    override fun selectActiveSlot(slotId: String) =
        owner.selectActiveSlot(slotId)

    override fun addAndSelectCity(city: WeatherLocation): String =
        owner.addAndSelectCity(city)

    override suspend fun searchCities(query: String, adminFilter: String?): List<WeatherLocation> =
        owner.searchCities(query, adminFilter)

    override fun removeCity(slotId: String) =
        owner.removeCity(slotId)

    override fun moveSavedCity(fromIndex: Int, toIndex: Int) =
        owner.moveSavedCity(fromIndex, toIndex)

    override fun setUseAutoLocation(enabled: Boolean) =
        owner.setUseAutoLocation(enabled)

    override fun setSourceMode(mode: WeatherSourceMode) =
        owner.setSourceMode(mode)

    override fun setTemperatureUnit(unit: TemperatureUnit) =
        owner.setTemperatureUnit(unit)

    override fun setPressureUnit(unit: PressureUnit) =
        owner.setPressureUnit(unit)

    override fun setWindSpeedUnit(unit: WindSpeedUnit) =
        owner.setWindSpeedUnit(unit)

    override fun saveQWeatherConfig(apiHost: String, apiKey: String?, defaultCity: String) =
        owner.saveQWeatherConfig(apiHost, apiKey, defaultCity)

    override fun clearQWeatherConfig() =
        owner.clearQWeatherConfig()

    override suspend fun testQWeatherConnection(
        overrideHost: String?,
        overrideKey: String?,
    ): QWeatherConnectivityResult =
        owner.testQWeatherConnection(overrideHost, overrideKey)
}
