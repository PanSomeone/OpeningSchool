package com.openschedule.core.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * 校验全部 9 个云端托管的华农原生插件包（plugins/hzau.*-<version>.osplugin）：
 * 1. plugin.json 满足 ModuleManifestValidator 全部规则；
 * 2. classes.dex 具备合法 DEX 头且包含声明的入口类；
 * 3. feature/plugins/src/main/assets 中不含本地 .osplugin 二进制；
 * 4. feature/plugins/src/main/assets/market_catalog.json 与 market/catalog.json 中的
 *    url (Gitee)、fallbackUrl (GitHub)、sha256 与 sizeBytes 与实际插件包一致，且无示例模块。
 */
class HzauPluginsPackageTest {

    @Serializable
    private data class CatalogFile(
        val version: Int = 2,
        val plugins: List<CatalogEntry> = emptyList(),
    )

    @Serializable
    private data class CatalogEntry(
        val id: String,
        val name: String,
        val version: String,
        val url: String,
        val fallbackUrl: String = "",
        val sha256: String,
        val sizeBytes: Long,
        val type: String,
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val expectedPlugins = mapOf(
        "hzau.calendar" to ("1.3.0" to "com.openschedule.plugin.hzau.calendar.CalendarPlugin"),
        "hzau.health" to ("2.3.1" to "com.openschedule.plugin.hzau.health.HealthCloudPlugin"),
        "hzau.utilities" to ("2.2.0" to "com.openschedule.plugin.hzau.utilities.UtilitiesPlugin"),
        "hzau.mobility" to ("2.3.1" to "com.openschedule.plugin.hzau.mobility.MobilityPlugin"),
        "hzau.freeroom" to ("2.2.1" to "com.openschedule.plugin.hzau.freeroom.FreeRoomPlugin"),
        "hzau.library" to ("2.2.0" to "com.openschedule.plugin.hzau.library.LibraryPlugin"),
        "hzau.exams" to ("2.3.0" to "com.openschedule.plugin.hzau.exams.ExamsPlugin"),
        "hzau.venues" to ("2.3.1" to "com.openschedule.plugin.hzau.venues.VenuesPlugin"),
        "hzau.affairs" to ("2.2.0" to "com.openschedule.plugin.hzau.affairs.AffairsAndGuidePlugin"),
    )

    @Test
    fun allNineHzauPluginsArePackagedForCloudAndFreeOfDemos() {
        val repoRoot = findRepoRoot()
        val pluginsDir = File(repoRoot, "plugins")
        val assetsDir = File(repoRoot, "feature/plugins/src/main/assets")

        val bundledPackages = assetsDir.listFiles { f -> f.isFile && f.name.endsWith(".osplugin") }.orEmpty()
        assertTrue(
            "APK assets 中不应包含本地 .osplugin 包: ${bundledPackages.map { it.name }}",
            bundledPackages.isEmpty(),
        )

        val assetCatalog = json.decodeFromString(
            CatalogFile.serializer(),
            File(assetsDir, "market_catalog.json").readText(),
        )
        val rootCatalog = json.decodeFromString(
            CatalogFile.serializer(),
            File(repoRoot, "market/catalog.json").readText(),
        )

        listOf(
            "assets/market_catalog.json" to assetCatalog,
            "market/catalog.json" to rootCatalog,
        ).forEach { (label, catalog) ->
            assertFalse(
                "$label 不应包含示例模块 demo.*",
                catalog.plugins.any { it.id.startsWith("demo.") },
            )
            assertEquals("$label 插件总数应为 9", expectedPlugins.size, catalog.plugins.size)
        }

        expectedPlugins.forEach { (id, spec) ->
            val (expectedVersion, expectedEntryClass) = spec
            val pkgName = "$id-$expectedVersion.osplugin"
            val pkg = File(pluginsDir, pkgName)
            assertTrue("缺少云端发布插件包: ${pkg.absolutePath}", pkg.isFile)

            ZipFile(pkg).use { zip ->
                val manifestEntry = zip.getEntry("plugin.json")
                requireNotNull(manifestEntry) { "$id 缺少 plugin.json" }
                val manifest = json.decodeFromString(
                    ModuleManifest.serializer(),
                    zip.getInputStream(manifestEntry).bufferedReader().use { it.readText() },
                )
                ModuleManifestValidator.validate(manifest)
                assertEquals(id, manifest.id)
                assertEquals(expectedVersion, manifest.version)
                assertEquals(ModuleManifest.API_V2, manifest.apiVersion)
                assertEquals(ModuleManifest.TYPE_NATIVE, manifest.type)
                assertEquals("classes.dex", manifest.entry)
                assertEquals(expectedEntryClass, manifest.entryClass)

                val dexEntry = zip.getEntry("classes.dex")
                requireNotNull(dexEntry) { "$id 缺少 classes.dex" }
                val dex = zip.getInputStream(dexEntry).use { it.readBytes() }
                assertEquals("dex\n", String(dex.copyOf(4), Charsets.US_ASCII))
                val dexLatin = String(dex, Charsets.ISO_8859_1)
                assertTrue(
                    "$id dex 缺少入口类 $expectedEntryClass",
                    dexLatin.contains(expectedEntryClass.replace('.', '/')),
                )
            }

            val actualHash = sha256(pkg)
            val actualSize = pkg.length()
            val expectedGiteeUrl = "https://gitee.com/PanSomeone/OpeningSchool/raw/main/plugins/$pkgName"
            val expectedGithubUrl = "https://raw.githubusercontent.com/PanSomeone/OpeningSchool/main/plugins/$pkgName"

            listOf(
                "assets/market_catalog.json" to assetCatalog,
                "market/catalog.json" to rootCatalog,
            ).forEach { (label, catalog) ->
                val item = catalog.plugins.firstOrNull { it.id == id }
                requireNotNull(item) { "$label 未注册插件 $id" }
                assertEquals("$label $id type 应为 module", "module", item.type)
                assertEquals("$label $id version 不匹配", expectedVersion, item.version)
                assertEquals("$label $id url 应指向 Gitee 云端", expectedGiteeUrl, item.url)
                assertEquals("$label $id fallbackUrl 应指向 GitHub 云端", expectedGithubUrl, item.fallbackUrl)
                assertEquals("$label $id sha256 不匹配", actualHash, item.sha256)
                assertEquals("$label $id sizeBytes 不匹配", actualSize, item.sizeBytes)
            }
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(file.readBytes())
        return md.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun findRepoRoot(): File {
        var current = File("").absoluteFile
        repeat(6) {
            if (File(current, "settings.gradle.kts").isFile) return current
            current = current.parentFile ?: error("找不到仓库根目录")
        }
        error("找不到仓库根目录")
    }
}
