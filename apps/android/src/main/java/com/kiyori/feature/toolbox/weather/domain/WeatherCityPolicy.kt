package com.kiyori.feature.toolbox.weather.domain

/** 纯城市规则。持久化与网络刷新仍只由 WeatherRepository 执行。 */
internal object WeatherCityPolicy {
    const val MAX_SAVED_CITIES = 12
    const val LIMIT_MESSAGE = "最多可保存 12 个城市，请先移除一个城市再添加"

    fun add(config: WeatherConfig, city: WeatherLocation): WeatherConfig {
        require(city.coordinates.isValid() && city.name.isNotBlank()) { "城市名称或坐标无效" }
        val manual = city.copy(
            id = if (city.id == WEATHER_AUTO_LOCATION_ID || city.id.isBlank()) {
                WeatherLocation.manualId(city.latitude, city.longitude, city.qweatherLocationId)
            } else city.id,
            isCurrentLocation = false,
        )
        val existing = config.savedCities.firstOrNull { it.isSamePlaceAs(manual) }
        if (existing != null) return config.copy(activeCityId = existing.id)
        // 不截断列表后返回一个不存在的 ID。已保存的城市在满额时仍可切换。
        require(config.savedCities.size < MAX_SAVED_CITIES) { LIMIT_MESSAGE }
        return config.copy(savedCities = config.savedCities + manual, activeCityId = manual.id)
    }

    fun remove(config: WeatherConfig, id: String): WeatherConfig {
        if (config.savedCities.none { it.id == id }) return config
        val remaining = config.savedCities.filterNot { it.id == id }
        val next = config.copy(
            useAutoLocation = config.useAutoLocation || remaining.isEmpty(),
            savedCities = remaining,
        )
        val slots = next.citySlotIds()
        return next.copy(activeCityId = config.activeCityId?.takeIf { it in slots } ?: slots.first())
    }

    /** 同名城市只有明确指定唯一 ID 才可修改，防止 AI 误删另一个地区。 */
    fun savedTarget(cities: List<WeatherLocation>, input: String): WeatherLocation {
        return findSaved(cities, input) ?: throw IllegalArgumentException("已保存城市中未找到：$input")
    }

    fun findSaved(cities: List<WeatherLocation>, input: String): WeatherLocation? {
        val target = input.trim()
        require(target.isNotEmpty()) { "请提供城市名或城市 ID" }
        cities.firstOrNull { it.id == target }?.let { return it }
        val matches = cities.filter {
            it.name.removeSuffix("市").equals(target.removeSuffix("市"), ignoreCase = true) ||
                it.qweatherLocationId == target
        }
        require(matches.size <= 1) { "有多个同名城市，请先用 list 获取城市 ID，再指定唯一 ID" }
        return matches.singleOrNull()
    }

    fun searchMatches(
        online: List<WeatherLocation>,
        offline: List<WeatherLocation>,
        preferOnline: Boolean,
        adminFilter: String?,
    ): List<WeatherLocation> {
        val region = adminFilter?.trim().orEmpty()
        val ordered = if (preferOnline) online + offline else offline + online
        val results = mutableListOf<WeatherLocation>()
        for (location in ordered) {
            if (!location.coordinates.isValid() || location.name.isBlank()) continue
            if (region.isNotEmpty() && !location.admin.contains(region, ignoreCase = true) &&
                !location.country.contains(region, ignoreCase = true)
            ) continue
            if (results.none { it.isSamePlaceAs(location) }) results.add(location)
            if (results.size == 20) break
        }
        return results
    }
}
