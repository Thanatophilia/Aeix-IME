package org.aeix.ime

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

internal const val MODEL_TYPE_CHARACTER = "character-ngram"
internal const val MODEL_TYPE_PHRASE = "phrase-ngram"

internal data class PredictionModelInfo(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val license: String,
    val sizeBytes: Long,
    val builtin: Boolean,
    val directory: File?,
    val modelType: String = MODEL_TYPE_CHARACTER
)

internal data class RemotePredictionModel(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val license: String,
    val sizeBytes: Long,
    val sha256: String,
    val url: String
)

/** Built-in and installed prediction packs; network access is only used by explicit list/download calls. */
internal object PredictionModelStore {
    const val DEFAULT_MANIFEST_URL =
        "https://github.com/Thanatophilia/Aeix-IME/releases/download/model-packs/manifest.json"
    private const val PACK_FORMAT = 1
    private const val PACKS_DIRECTORY = "prediction-packs"
    private const val MANIFEST_FILE = "manifest.json"
    private const val MAX_MANIFEST_BYTES = 1_000_000L
    private const val MAX_PACK_BYTES = 200_000_000L
    private const val MAX_UNCOMPRESSED_BYTES = 300_000_000L
    private const val MAX_PACK_ENTRIES = 32
    private const val BUFFER_BYTES = 64 * 1024
    private val MODEL_ID = Regex("[a-z0-9][a-z0-9._-]{0,63}")
    private val SHA256 = Regex("[0-9a-f]{64}")
    private val ENTRY_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

    private data class PackFile(val name: String, val sha256: String, val sizeBytes: Long)

    fun packsDirectory(context: Context): File = File(context.filesDir, PACKS_DIRECTORY)

    fun builtinModel(context: Context): PredictionModelInfo? {
        if (!PredictionPrefs.hasBuiltinIndex(context)) return null
        val assets = context.assets
        val size = runCatching {
            assets.openFd("prediction/${PhrasePredictionIndex.ASSET_NAME}").use { it.length }
        }.getOrDefault(0L).coerceAtLeast(0L)
        return PredictionModelInfo(
            id = PredictionPrefs.BUILTIN_MODEL_ID,
            name = "内置 LCCC 对话联想模型",
            version = "1.0",
            description = "随应用打包的 LCCC-base 与 OpenSubtitles 对话语料词/短语级联想模型（AIXPRED2）。",
            license = "LCCC MIT; OpenSubtitles/OPUS terms; jieba MIT; OpenCC Apache-2.0",
            sizeBytes = size,
            builtin = true,
            directory = null,
            modelType = MODEL_TYPE_PHRASE
        )
    }

    fun installedModels(context: Context): List<PredictionModelInfo> {
        val root = packsDirectory(context)
        val directories = root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }.orEmpty()
        return directories.mapNotNull { directory ->
            runCatching { readInstalledModel(directory) }.getOrNull()
        }.sortedWith(compareBy({ it.name.lowercase() }, { it.id }))
    }

    fun resolveModel(context: Context, modelId: String): PredictionModelInfo? {
        if (modelId == PredictionPrefs.BUILTIN_MODEL_ID || modelId.isBlank()) return builtinModel(context)
        if (!MODEL_ID.matches(modelId)) return null
        val directory = File(packsDirectory(context), modelId)
        if (!directory.isDirectory) return null
        return runCatching { readInstalledModel(directory) }.getOrNull()
    }

    fun activeModel(context: Context): PredictionModelInfo? {
        val activeId = PredictionPrefs.getActiveModelId(context)
        val resolved = resolveModel(context, activeId)
        if (resolved != null) return resolved
        if (activeId != PredictionPrefs.BUILTIN_MODEL_ID) return builtinModel(context)
        return null
    }

    fun openIndex(context: Context): PredictionSource {
        val model = activeModel(context) ?: error("No prediction model is available")
        return openIndex(context, model)
    }

    fun openIndex(context: Context, model: PredictionModelInfo): PredictionSource =
        if (model.builtin) PhrasePredictionIndex.open(context.assets)
        else when (model.modelType) {
            MODEL_TYPE_PHRASE -> PhrasePredictionIndex.openDirectory(requireNotNull(model.directory))
            else -> CharacterPredictionIndex.openDirectory(requireNotNull(model.directory))
        }

    fun installPack(context: Context, input: InputStream): PredictionModelInfo {
        val packs = packsDirectory(context)
        packs.mkdirs()
        val temp = File(packs, ".import-${System.nanoTime()}.tmp")
        try {
            FileOutputStream(temp).use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_PACK_BYTES) { "模型包文件过大" }
                    output.write(buffer, 0, read)
                }
            }
            return installPackFile(context, temp)
        } finally {
            temp.delete()
        }
    }

    fun downloadPack(
        context: Context,
        remote: RemotePredictionModel,
        onProgress: ((Long, Long) -> Unit)? = null
    ): PredictionModelInfo {
        require(MODEL_ID.matches(remote.id) && remote.id != PredictionPrefs.BUILTIN_MODEL_ID) { "无效的模型 ID" }
        require(SHA256.matches(remote.sha256)) { "模型校验值无效" }
        require(remote.sizeBytes in 1..MAX_PACK_BYTES) { "模型大小无效" }
        require(remote.url.startsWith("https://")) { "模型下载地址必须使用 HTTPS" }
        val packs = packsDirectory(context)
        packs.mkdirs()
        val temp = File(packs, ".download-${System.nanoTime()}.tmp")
        val connection = openConnection(remote.url)
        try {
            val declared = connection.getHeaderField("Content-Length")?.trim()?.toLongOrNull() ?: -1L
            if (declared >= 0) require(declared == remote.sizeBytes) { "模型包大小与清单不符" }
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var lastReported = 0L
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= remote.sizeBytes) { "模型包大小超出预期" }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        if (onProgress != null && (total - lastReported >= 512 * 1024 || total == remote.sizeBytes)) {
                            lastReported = total
                            onProgress(total, remote.sizeBytes)
                        }
                    }
                }
            }
            require(total == remote.sizeBytes) { "模型包大小与清单不符" }
            require(hex(digest.digest()) == remote.sha256) { "模型包校验失败" }
            return installPackFile(context, temp, remote.id, remote.version)
        } finally {
            temp.delete()
            connection.disconnect()
        }
    }

    fun fetchManifest(url: String = DEFAULT_MANIFEST_URL): List<RemotePredictionModel> {
        val connection = openConnection(url)
        try {
            val text = connection.inputStream.use { input ->
                readLimited(input, MAX_MANIFEST_BYTES, "模型清单过大").toString(Charsets.UTF_8)
            }
            return parseRemoteManifest(text)
        } finally {
            connection.disconnect()
        }
    }

    fun parseRemoteManifest(text: String): List<RemotePredictionModel> {
        val root = JSONObject(text)
        require(root.optInt("format", -1) == PACK_FORMAT) { "不支持的模型清单格式" }
        val array = root.optJSONArray("models") ?: error("模型清单缺少模型列表")
        val models = ArrayList<RemotePredictionModel>(array.length())
        val ids = HashSet<String>()
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val id = item.optString("id")
            require(MODEL_ID.matches(id) && id != PredictionPrefs.BUILTIN_MODEL_ID) { "无效的模型 ID：$id" }
            require(ids.add(id)) { "模型清单包含重复 ID：$id" }
            val name = item.optString("name")
            require(name.isNotBlank()) { "模型缺少名称：$id" }
            val version = item.optString("version")
            require(version.isNotBlank()) { "模型缺少版本：$id" }
            val size = item.optLong("sizeBytes", -1L)
            require(size in 1..MAX_PACK_BYTES) { "模型大小无效：$id" }
            val sha256 = item.optString("sha256").lowercase()
            require(SHA256.matches(sha256)) { "模型校验值无效：$id" }
            val url = item.optString("url")
            require(url.startsWith("https://")) { "模型下载地址必须使用 HTTPS：$id" }
            models.add(RemotePredictionModel(
                id = id,
                name = name,
                version = version,
                description = item.optString("description"),
                license = item.optString("license"),
                sizeBytes = size,
                sha256 = sha256,
                url = url
            ))
        }
        return models
    }

    fun deleteModel(context: Context, modelId: String): Boolean {
        if (modelId == PredictionPrefs.BUILTIN_MODEL_ID || !MODEL_ID.matches(modelId)) return false
        val directory = File(packsDirectory(context), modelId)
        if (!directory.isDirectory) return false
        val deleted = directory.deleteRecursively()
        if (deleted && PredictionPrefs.getActiveModelId(context) == modelId) {
            PredictionPrefs.setActiveModelId(context, PredictionPrefs.BUILTIN_MODEL_ID)
        }
        return deleted
    }

    private fun readInstalledModel(directory: File): PredictionModelInfo {
        val manifestFile = File(directory, MANIFEST_FILE)
        require(manifestFile.isFile) { "模型清单不存在" }
        val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
        val files = validatePackManifest(manifest)
        val id = manifest.getString("id")
        require(id == directory.name) { "模型目录与清单不匹配" }
        return PredictionModelInfo(
            id = id,
            name = manifest.optString("name", id),
            version = manifest.optString("version", "1.0"),
            description = manifest.optString("description"),
            license = manifest.optString("license"),
            sizeBytes = files.sumOf { it.sizeBytes },
            builtin = false,
            directory = directory,
            modelType = manifest.optString("modelType", MODEL_TYPE_CHARACTER)
        )
    }

    private fun validatePackManifest(manifest: JSONObject): List<PackFile> {
        require(manifest.optInt("format", -1) == PACK_FORMAT) { "不支持的模型包格式" }
        val id = manifest.optString("id")
        require(MODEL_ID.matches(id) && id != PredictionPrefs.BUILTIN_MODEL_ID) { "无效的模型 ID" }
        require(manifest.optString("name").isNotBlank()) { "模型缺少名称" }
        require(manifest.optString("version").isNotBlank()) { "模型缺少版本" }
        val modelType = manifest.optString("modelType", MODEL_TYPE_CHARACTER)
        require(modelType == MODEL_TYPE_CHARACTER || modelType == MODEL_TYPE_PHRASE) { "不支持的模型类型" }
        val array = manifest.optJSONArray("files") ?: error("模型清单缺少文件列表")
        require(array.length() in 1..MAX_PACK_ENTRIES) { "模型文件列表无效" }
        val files = ArrayList<PackFile>(array.length())
        val names = HashSet<String>()
        var total = 0L
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val name = item.optString("name")
            require(ENTRY_NAME.matches(name) && name != MANIFEST_FILE) { "无效的模型文件名" }
            require(names.add(name)) { "模型清单包含重复文件" }
            val sha256 = item.optString("sha256").lowercase()
            require(SHA256.matches(sha256)) { "模型文件校验值无效" }
            val size = item.optLong("sizeBytes", -1L)
            require(size >= 0) { "模型文件大小无效" }
            total += size
            require(total <= MAX_UNCOMPRESSED_BYTES) { "模型文件过大" }
            files.add(PackFile(name, sha256, size))
        }
        when (modelType) {
            MODEL_TYPE_PHRASE -> require(files.any { it.name == PhrasePredictionIndex.ASSET_NAME }) { "模型包缺少词级索引" }
            else -> {
                require(files.any { it.name == CharacterPredictionIndex.BIGRAM_ASSET }) { "模型包缺少单字索引" }
                require(files.any { it.name == CharacterPredictionIndex.TRIGRAM_ASSET }) { "模型包缺少双字索引" }
            }
        }
        return files
    }

    private fun installPackFile(
        context: Context,
        packFile: File,
        expectedId: String? = null,
        expectedVersion: String? = null
    ): PredictionModelInfo {
        val packs = packsDirectory(context)
        packs.mkdirs()
        val staging = File(packs, ".staging-${System.nanoTime()}")
        require(staging.mkdirs()) { "无法创建模型暂存目录" }
        try {
            val manifestBytes = readPackManifest(packFile)
            val manifest = JSONObject(String(manifestBytes, Charsets.UTF_8))
            val files = validatePackManifest(manifest)
            val id = manifest.getString("id")
            val version = manifest.getString("version")
            if (expectedId != null) require(id == expectedId) { "模型包 ID 与清单不符" }
            if (expectedVersion != null) require(version == expectedVersion) { "模型包版本与清单不符" }
            extractPackFiles(packFile, staging, files.associateBy { it.name })
            File(staging, MANIFEST_FILE).writeBytes(manifestBytes)
            when (manifest.optString("modelType", MODEL_TYPE_CHARACTER)) {
                MODEL_TYPE_PHRASE -> PhrasePredictionIndex.openDirectory(staging)
                else -> CharacterPredictionIndex.openDirectory(staging)
            }
            val target = File(packs, id)
            val backup = File(packs, ".old-$id-${System.nanoTime()}")
            var movedOld = false
            if (target.exists()) {
                require(target.renameTo(backup)) { "无法替换已有模型" }
                movedOld = true
            }
            if (!staging.renameTo(target)) {
                if (movedOld && backup.exists()) backup.renameTo(target)
                error("无法安装模型")
            }
            if (movedOld) backup.deleteRecursively()
            return readInstalledModel(target)
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    private fun readPackManifest(packFile: File): ByteArray {
        var manifestBytes: ByteArray? = null
        ZipInputStream(FileInputStream(packFile)).use { zip ->
            var entries = 0
            var scanned = 0L
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                require(entries <= MAX_PACK_ENTRIES) { "模型包文件数量过多" }
                require(!entry.isDirectory) { "模型包不能包含目录" }
                val name = entry.name
                require(ENTRY_NAME.matches(name)) { "模型包包含非法文件名" }
                if (name == MANIFEST_FILE) {
                    require(manifestBytes == null) { "模型包包含重复清单" }
                    manifestBytes = readLimited(zip, MAX_MANIFEST_BYTES, "模型清单过大")
                } else {
                    require(scanned <= MAX_UNCOMPRESSED_BYTES) { "模型包内容过大" }
                    scanned += drain(zip, MAX_UNCOMPRESSED_BYTES - scanned)
                }
            }
        }
        return manifestBytes ?: error("模型包缺少 manifest.json")
    }

    private fun extractPackFiles(packFile: File, staging: File, expected: Map<String, PackFile>) {
        val found = HashSet<String>()
        ZipInputStream(FileInputStream(packFile)).use { zip ->
            var entries = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                require(entries <= MAX_PACK_ENTRIES) { "模型包文件数量过多" }
                require(!entry.isDirectory) { "模型包不能包含目录" }
                val name = entry.name
                if (name == MANIFEST_FILE) continue
                require(ENTRY_NAME.matches(name)) { "模型包包含非法文件名" }
                val file = expected[name] ?: error("模型包包含未声明文件：$name")
                require(found.add(name)) { "模型包包含重复文件：$name" }
                val destination = File(staging, name)
                FileOutputStream(destination).use { output ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(BUFFER_BYTES)
                    var total = 0L
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= file.sizeBytes) { "模型文件大小不符：$name" }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                    require(total == file.sizeBytes) { "模型文件大小不符：$name" }
                    require(hex(digest.digest()) == file.sha256) { "模型文件校验失败：$name" }
                }
            }
        }
        require(found == expected.keys) { "模型包缺少文件" }
    }

    private fun readLimited(input: InputStream, limit: Long, message: String): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= limit) { message }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun drain(input: InputStream, remaining: Long): Long {
        require(remaining >= 0) { "模型包内容过大" }
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= remaining) { "模型包内容过大" }
        }
        return total
    }

    private fun openConnection(urlString: String): HttpsURLConnection {
        var current = URL(urlString)
        var redirects = 0
        while (true) {
            require(current.protocol == "https") { "仅支持 HTTPS 下载" }
            val connection = current.openConnection() as? HttpsURLConnection ?: error("仅支持 HTTPS 下载")
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "Aeix-IME")
            connection.setRequestProperty("Accept", "application/json, application/octet-stream")
            val code = connection.responseCode
            if (code in 300..399 && code != 304) {
                val location = connection.getHeaderField("Location") ?: run {
                    connection.disconnect()
                    error("下载重定向缺少地址")
                }
                connection.disconnect()
                redirects++
                require(redirects <= 5) { "下载重定向次数过多" }
                current = URL(current, location)
                continue
            }
            if (code != HttpURLConnection.HTTP_OK) {
                connection.disconnect()
                error("下载失败：HTTP $code")
            }
            return connection
        }
    }

    private fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            append("0123456789abcdef"[value ushr 4])
            append("0123456789abcdef"[value and 0x0f])
        }
    }
}
