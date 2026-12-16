package com.openschedule.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `autoUpdatePlugins defaults to true`() {
        val settings = AppSettings()
        assertTrue(settings.autoUpdatePlugins)
    }

    @Test
    fun `legacy settings json without autoUpdatePlugins deserializes as enabled`() {
        val legacyJson = """{"themeMode":"DARK","navOpacity":0.88}"""
        val decoded = json.decodeFromString<AppSettings>(legacyJson)
        assertTrue(decoded.autoUpdatePlugins)
    }

    @Test
    fun `explicit autoUpdatePlugins false is preserved`() {
        val raw = """{"autoUpdatePlugins":false}"""
        val decoded = json.decodeFromString<AppSettings>(raw)
        assertFalse(decoded.autoUpdatePlugins)
    }
}
