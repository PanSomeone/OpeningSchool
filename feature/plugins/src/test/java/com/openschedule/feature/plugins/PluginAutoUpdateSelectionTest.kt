package com.openschedule.feature.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginAutoUpdateSelectionTest {

    @Test
    fun `selects only installed module plugins with newer remote version`() {
        val catalog = listOf(
            MarketPlugin(
                id = "hzau.venues",
                name = "智慧场馆预约",
                version = "2.3.0",
                type = MarketPlugin.TYPE_MODULE,
            ),
            MarketPlugin(
                id = "hzau.health",
                name = "健康云与校园跑",
                version = "2.3.1",
                type = MarketPlugin.TYPE_MODULE,
            ),
            MarketPlugin(
                id = "hzau.library",
                name = "图书馆服务",
                version = "2.1.0",
                type = MarketPlugin.TYPE_MODULE,
            ),
            MarketPlugin(
                id = "external.apk",
                name = "APK 插件",
                version = "2.0.0",
                type = MarketPlugin.TYPE_APK,
            ),
        )
        val installed = mapOf(
            "hzau.venues" to "2.2.0",
            "hzau.health" to "2.3.1",
            "external.apk" to "1.0.0",
        )

        val updatable = PluginMarketViewModel.findUpdatableInstalledPlugins(catalog, installed)

        assertEquals(listOf("hzau.venues"), updatable.map { it.id })
    }

    @Test
    fun `compareSemver compares major minor patch cleanly`() {
        assertTrue(PluginMarketViewModel.compareSemver("2.3.0", "2.2.9") > 0)
        assertTrue(PluginMarketViewModel.compareSemver("v2.3.1", "2.3.1") == 0)
        assertTrue(PluginMarketViewModel.compareSemver("2.3.0", "2.3.1") < 0)
    }
}
