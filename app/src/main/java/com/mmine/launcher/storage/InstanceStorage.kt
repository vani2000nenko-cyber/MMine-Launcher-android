package com.mmine.launcher.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * File-system manager rooted at [Context.getExternalFilesDir].
 * All instance paths are sanitized to prevent directory traversal.
 */
class InstanceStorage(private val context: Context) {

    private val baseDir: File
        get() = (context.getExternalFilesDir(null) ?: context.filesDir).apply { mkdirs() }

    private val instancesDir: File
        get() = File(baseDir, "instances").apply { mkdirs() }

    private val profilesFile: File
        get() = File(baseDir, "profiles.json")

    private val templatesFile: File
        get() = File(baseDir, "templates.json")

    private fun safeSegment(raw: String, fallback: String): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9._-]"), "")
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") fallback else cleaned
    }

    fun instanceDir(loader: String, version: String): File {
        val safeLoader = safeSegment(loader.lowercase(), "vanilla")
        val safeVersion = safeSegment(version, "1.20.1")
        return File(File(instancesDir, safeLoader), safeVersion).apply { mkdirs() }
    }

    fun modsDir(loader: String, version: String): File =
        File(instanceDir(loader, version), "mods").apply { mkdirs() }

    fun savesDir(loader: String, version: String): File =
        File(instanceDir(loader, version), "saves").apply { mkdirs() }

    fun readProfilesJson(): String =
        if (profilesFile.exists()) profilesFile.readText() else ""

    fun upsertProfile(profile: JSONObject) {
        val name = profile.optString("name").trim()
        val array = if (profilesFile.exists()) {
            try { JSONArray(profilesFile.readText()) } catch (_: Exception) { JSONArray() }
        } else {
            JSONArray()
        }
        val updated = JSONArray()
        var replaced = false
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("name").equals(name, ignoreCase = true)) {
                updated.put(profile)
                replaced = true
            } else {
                updated.put(item)
            }
        }
        if (!replaced) updated.put(profile)
        profilesFile.writeText(updated.toString())
    }

    fun readTemplatesJson(): String =
        if (templatesFile.exists()) templatesFile.readText() else "[]"

    fun writeTemplatesJson(json: String) {
        templatesFile.writeText(json)
    }

    fun getInstalledVersionsJson(): String {
        val out = JSONArray()
        val loaders = instancesDir.listFiles { f -> f.isDirectory }.orEmpty()
        for (loaderDir in loaders) {
            val versions = loaderDir.listFiles { f -> f.isDirectory }.orEmpty()
            for (vDir in versions) {
                out.put(
                    JSONObject()
                        .put("loader", loaderDir.name)
                        .put("version", vDir.name)
                )
            }
        }
        return out.toString()
    }

    fun listModsJson(loader: String, version: String): String {
        val out = JSONArray()
        val files = modsDir(loader, version).listFiles { f ->
            f.isFile && (f.name.endsWith(".jar") || f.name.endsWith(".jar.disabled"))
        }.orEmpty().sortedBy { it.name.lowercase() }
        for (f in files) {
            out.put(
                JSONObject()
                    .put("name", f.name)
                    .put("enabled", !f.name.endsWith(".disabled"))
                    .put("sizeBytes", f.length())
            )
        }
        return out.toString()
    }

    fun toggleMod(loader: String, version: String, fileName: String): Boolean {
        val dir = modsDir(loader, version)
        val safeName = File(fileName).name
        val target = File(dir, safeName)
        if (!target.exists() || !target.isFile) return false
        val newName = if (safeName.endsWith(".jar.disabled")) {
            safeName.removeSuffix(".disabled")
        } else if (safeName.endsWith(".jar")) {
            "$safeName.disabled"
        } else {
            return false
        }
        return target.renameTo(File(dir, newName))
    }

    fun deleteMod(loader: String, version: String, fileName: String): Boolean {
        val dir = modsDir(loader, version)
        val safeName = File(fileName).name
        val target = File(dir, safeName)
        if (!target.exists() || !target.isFile) return false
        return target.delete()
    }

    fun importMod(context: Context, uri: Uri, loader: String, version: String): Result<String> {
        val displayName = queryDisplayName(context, uri) ?: "imported_mod.jar"
        val safeName = File(displayName).name
        if (!safeName.lowercase().endsWith(".jar")) {
            return Result.failure(IllegalArgumentException("Можно импортировать только .jar файлы."))
        }
        val dest = File(modsDir(loader, version), safeName)
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return Result.failure(IllegalStateException("Не удалось открыть выбранный файл."))
            Result.success(safeName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun importWorldZip(context: Context, uri: Uri, loader: String, version: String): Result<String> {
        val displayName = queryDisplayName(context, uri) ?: "world.zip"
        if (!displayName.lowercase().endsWith(".zip")) {
            return Result.failure(IllegalArgumentException("Можно импортировать только .zip архивы миров."))
        }
        val worldName = safeSegment(displayName.removeSuffix(".zip").removeSuffix(".ZIP"), "imported_world")
        val targetDir = File(savesDir(loader, version), worldName)
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        var hasLevelDat = false
        var totalBytes = 0L
        val maxBytes = 1024L * 1024L * 1024L // 1 GB safety limit

        return try {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(raw).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/')
                        if (name.contains("..") || name.startsWith("/")) {
                            targetDir.deleteRecursively()
                            return Result.failure(SecurityException("Небезопасный путь в архиве: $name"))
                        }
                        if (name == "level.dat" || name.endsWith("/level.dat")) {
                            hasLevelDat = true
                        }
                        val outFile = File(targetDir, name).canonicalFile
                        if (!outFile.path.startsWith(targetDir.canonicalPath)) {
                            targetDir.deleteRecursively()
                            return Result.failure(SecurityException("Выход за пределы папки мира."))
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            outFile.outputStream().use { out ->
                                val buf = ByteArray(8192)
                                var read: Int
                                while (zis.read(buf).also { read = it } != -1) {
                                    totalBytes += read
                                    if (totalBytes > maxBytes) {
                                        targetDir.deleteRecursively()
                                        return Result.failure(IllegalArgumentException("Архив мира превышает 1 ГБ."))
                                    }
                                    out.write(buf, 0, read)
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: return Result.failure(IllegalStateException("Не удалось открыть архив."))

            if (!hasLevelDat) {
                targetDir.deleteRecursively()
                return Result.failure(IllegalArgumentException("В архиве не найден level.dat."))
            }
            Result.success(worldName)
        } catch (e: Exception) {
            targetDir.deleteRecursively()
            Result.failure(e)
        }
    }

    fun listWorldsJson(loader: String, version: String): String {
        val out = JSONArray()
        val dirs = savesDir(loader, version).listFiles { f ->
            f.isDirectory && File(f, "level.dat").exists()
        }.orEmpty().sortedBy { it.name.lowercase() }
        for (d in dirs) out.put(d.name)
        return out.toString()
    }

    fun maintenanceStatsJson(loader: String, version: String): String {
        val root = instanceDir(loader, version)
        val logsDir = File(root, "logs")
        val crashDir = File(root, "crash-reports")
        val tempDir = File(root, "temp")
        return JSONObject()
            .put("logs", dirSize(logsDir))
            .put("crashes", dirSize(crashDir))
            .put("temp", dirSize(tempDir))
            .toString()
    }

    /**
     * Deletes temporary files and logs older than 7 days while preserving
     * `latest.log`, `mods/`, and `saves/`. Returns freed bytes.
     */
    fun clearOldLogsAndTemp(loader: String, version: String): Long {
        val root = instanceDir(loader, version)
        val cutoff = System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L
        var freed = 0L

        val logsDir = File(root, "logs")
        if (logsDir.exists()) {
            logsDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name != "latest.log" && f.lastModified() < cutoff) {
                    val len = f.length()
                    if (f.delete()) freed += len
                }
            }
        }

        val tempDir = File(root, "temp")
        if (tempDir.exists()) {
            tempDir.walkBottomUp().forEach { f ->
                if (f.isFile && f != tempDir) {
                    val len = f.length()
                    if (f.delete()) freed += len
                }
            }
        }
        return freed
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }
}
