package com.kiyori.integration.ai.navigation

import com.kiyori.app.ai.navigation.AppRouterGateway

internal fun openEnvironmentSetup(category: String, components: String) {
    AppRouterGateway.navigate(
        "native.environment_setup",
        mapOf("category" to category, "components" to components),
    )
}
