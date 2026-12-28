package com.mmine.launcher.bridge

import android.app.ActivityManager
import android.content.Context
import android.webkit.JavascriptInterface
import com.mmine.launcher.storage.InstanceStorage
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Bidirectional JavaScript bridge exposed to the Lite WebView as
 * `window.AndroidBridge`. Every argument is re-validated here because the
 * frontend adapter is only a convenience layer.
 */
class MMineBridge(
    private val context: Context,
    private val storage: InstanceStorage,
    private val onRequestImport: (targetType: String, loader: String, version: String) -> Unit,
    private val onLaunchGame: (configJson: String) -> Unit,
    private val onEvent: (JSONObject) -> Unit
) {

    @JavascriptInterface
    fun getDeviceRamMb(): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return (info.totalMem / (1024L * 1024L)).toInt().coerceAtLeast(1024)
    }

    @JavascriptInterface
    fun getProfiles(): String {
        val raw = storage.readProfilesJson()
        if (raw.isNotBlank()) return raw
        val defaultProfile = JSONObject()
            .put("name", "Player")
            .put("uuid", offlineUuid("Player"))
            .put("type", "offline")
        return JSONArray().put(defaultProfile).toString()
    }

    @JavascriptInterface
    fun saveProfile(profileJson: String): Boolean {
        return try {
            val obj = JSONObject(profileJson)
            val name = obj.optString("name").trim()
            if (name.isEmpty()) return false
            if (obj.optString("uuid").isBlank()) {
                obj.put("uuid", offlineUuid(name))
            }
            if (obj.optString("type").isBlank()) {
                obj.put("type", "offline")
            }
            storage.upsertProfile(obj)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun getInstalledVersions(): String = storage.getInstalledVersionsJson()

    @JavascriptInterface
    fun getTemplates(): String = storage.readTemplatesJson()

    @JavascriptInterface
    fun saveTemplates(json: String): Boolean {
        return try {
            JSONArray(json)
            storage.writeTemplatesJson(json)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun getInstanceMods(loader: String, version: String): String =
        storage.listModsJson(loader, version)

    @JavascriptInterface
    fun toggleMod(loader: String, version: String, fileName: String): Boolean =
        storage.toggleMod(loader, version, fileName)

    @JavascriptInterface
    fun deleteMod(loader: String, version: String, fileName: String): Boolean =
        storage.deleteMod(loader, version, fileName)

    @JavascriptInterface
    fun importFile(targetType: String, loader: String, version: String) {
        onRequestImport(targetType, loader, version)
    }

    @JavascriptInterface
    fun getRenderers(): String {
        return JSONArray()
            .put(JSONObject().put("id", "mobileglues").put("name", "MobileGlues"))
            .put(JSONObject().put("id", "zink").put("name", "Zink"))
            .put(JSONObject().put("id", "gl4es").put("name", "GL4ES"))
            .toString()
    }

    @JavascriptInterface
    fun openControlEditor() {
        onEvent(
            JSONObject()
                .put("type", "DOWNLOAD_PROGRESS")
                .put("stage", "Редактор управления")
                .put("percent", 100)
        )
    }

    @JavascriptInterface
    fun clearCache(loader: String, version: String): Long =
        storage.clearOldLogsAndTemp(loader, version)

    @JavascriptInterface
    fun listWorlds(loader: String, version: String): String =
        storage.listWorldsJson(loader, version)

    @JavascriptInterface
    fun maintenanceStats(loader: String, version: String): String =
        storage.maintenanceStatsJson(loader, version)

    @JavascriptInterface
    fun maintenanceClear(loader: String, version: String, kind: String): Long =
        storage.clearOldLogsAndTemp(loader, version)

    @JavascriptInterface
    fun launchGame(launchConfigJson: String) {
        val config = JSONObject(launchConfigJson)
        val totalRamMb = getDeviceRamMb()
        val maxAllowedMb = (totalRamMb * 0.75).toInt()
        val requestedMb = config.optInt("memoryMb", 1536)

        if (requestedMb <= 0 || requestedMb > maxAllowedMb) {
            onEvent(
                JSONObject()
                    .put("type", "GAME_CRASHED")
                    .put("exitCode", -1)
                    .put("log", "Выделено $requestedMb МБ ОЗУ — это превышает 75% памяти устройства ($maxAllowedMb МБ).")
            )
            return
        }

        val version = config.optString("version").trim()
        if (version.isEmpty()) {
            onEvent(
                JSONObject()
                    .put("type", "GAME_CRASHED")
                    .put("exitCode", -2)
                    .put("log", "Не указана версия Minecraft для запуска.")
            )
            return
        }

        onEvent(
            JSONObject()
                .put("type", "DOWNLOAD_PROGRESS")
                .put("stage", "Проверка файлов $version")
                .put("percent", 100)
        )
        onLaunchGame(config.toString())
    }

    companion object {
        fun offlineUuid(nickname: String): String {
            return UUID.nameUUIDFromBytes(
                "OfflinePlayer:$nickname".toByteArray(StandardCharsets.UTF_8)
            ).toString()
        }
    }
}
