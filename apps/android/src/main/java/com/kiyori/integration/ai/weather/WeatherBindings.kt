package com.kiyori.integration.ai.weather

import android.content.Context
import com.kiyori.capability.weather.WeatherToolPort
import com.kiyori.feature.toolbox.weather.data.WeatherRepository
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspacePort

internal fun weatherWorkspace(context: Context): WeatherWorkspacePort =
    RepositoryWorkspacePort(WeatherRepository.getInstance(context.applicationContext))

internal fun weatherTool(context: Context): WeatherToolPort =
    RepositoryWeatherTool(context.applicationContext)
