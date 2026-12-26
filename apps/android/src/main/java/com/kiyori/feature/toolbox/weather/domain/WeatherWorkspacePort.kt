package com.kiyori.feature.toolbox.weather.domain

import kotlinx.coroutines.flow.StateFlow

interface WeatherWorkspacePort {
    val workspaceState: StateFlow<WeatherWorkspaceState>
    val offlineCities: List<WeatherLocation>
    fun searchOfflineCities(query: String): List<WeatherLocation>
    fun normalizeAndValidateHost(rawHost: String?): String?
    fun recordPermissionResult(granted: Boolean)
    fun ensureHydrated()
    fun refreshPrimary(force: Boolean = false)
    fun refreshSlot(slotId: String, force: Boolean = false)
    fun selectActiveSlot(slotId: String)
    fun addAndSelectCity(city: WeatherLocation): String
    suspend fun searchCities(query: String, adminFilter: String? = null): List<WeatherLocation>
    fun removeCity(slotId: String)
    fun moveSavedCity(fromIndex: Int, toIndex: Int)
    fun setUseAutoLocation(enabled: Boolean)
    fun setSourceMode(mode: WeatherSourceMode)
    fun setTemperatureUnit(unit: TemperatureUnit)
    fun setPressureUnit(unit: PressureUnit)
    fun setWindSpeedUnit(unit: WindSpeedUnit)
    fun saveQWeatherConfig(apiHost: String, apiKey: String?, defaultCity: String)
    fun clearQWeatherConfig()
    suspend fun testQWeatherConnection(
        overrideHost: String? = null,
        overrideKey: String? = null,
    ): QWeatherConnectivityResult
}
