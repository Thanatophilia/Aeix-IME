package org.aeix.ime

import android.util.JsonReader
import android.util.JsonToken
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import org.json.JSONArray
import org.json.JSONObject

internal object SettingsBackupCodec {
    private const val FORMAT = "aeix-settings-layout"
    private const val VERSION = 1

    fun read(stream: InputStream): SettingsBackupSnapshot {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            require(output.size() + count <= SettingsBackupPolicy.MAX_BYTES) { "备份文件超过 1 MiB" }
            output.write(buffer, 0, count)
        }
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return decode(decoder.decode(ByteBuffer.wrap(output.toByteArray())).toString())
    }

    fun encode(snapshot: SettingsBackupSnapshot): String {
        SettingsBackupPolicy.validate(snapshot)
        return JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("settings", JSONObject(snapshot.settings))
            .put("portraitLayout", encodeLayout(snapshot.portrait))
            .put("landscapeLayout", encodeLayout(snapshot.landscape))
            .put("keyContents", encodeContents(snapshot.contents)).toString(2).also {
                require(it.toByteArray(Charsets.UTF_8).size <= SettingsBackupPolicy.MAX_BYTES) { "备份文件超过 1 MiB" }
            }
    }

    fun decode(text: String): SettingsBackupSnapshot {
        require(text.toByteArray(Charsets.UTF_8).size <= SettingsBackupPolicy.MAX_BYTES) { "备份文件超过 1 MiB" }
        val root = parseObject(text)
        requireKeys(root, setOf("format", "version", "settings", "portraitLayout", "landscapeLayout", "keyContents"))
        require(root.get("format") == FORMAT) { "不是 Aeix 设置与布局备份" }
        require(root.get("version") == VERSION) { "不支持此备份版本，请使用兼容版本" }
        val settings = root.getJSONObject("settings")
        return SettingsBackupSnapshot(settings.keys().asSequence().associateWith { settings.get(it) },
            decodeLayout(root.getJSONObject("portraitLayout")), decodeLayout(root.getJSONObject("landscapeLayout")),
            decodeContents(root.getJSONObject("keyContents"))).also(SettingsBackupPolicy::validate)
    }

    fun encodeLayout(placements: Map<String, KeyPlacement>) = JSONObject().apply {
        placements.forEach { (id, placement) ->
            put(id, JSONArray(listOf(placement.x, placement.y, placement.width, placement.height)))
        }
    }

    fun encodeContents(contents: Map<String, KeyContent>) = JSONObject().apply {
        contents.forEach { (id, content) ->
            put(id, JSONObject().apply {
                content.text?.let { put("text", it) }
                content.hint?.let { put("hint", it) }
                content.longPressOptions?.let { put("longPressOptions", JSONArray(it)) }
            })
        }
    }

    private fun decodeLayout(json: JSONObject): Map<String, KeyPlacement> = json.keys().asSequence().associateWith { id ->
        val values = json.getJSONArray(id)
        require(values.length() == 4) { "按键位置应有四个数值" }
        val bounds = (0..3).map { index ->
            val value = values.get(index)
            require(value is Number && value.toDouble().isFinite()) { "按键位置必须是有限数值" }
            value.toFloat()
        }
        KeyPlacement(bounds[0], bounds[1], bounds[2], bounds[3])
    }

    private fun decodeContents(json: JSONObject): Map<String, KeyContent> = json.keys().asSequence().associateWith { id ->
        val content = json.getJSONObject(id)
        require(content.keys().asSequence().all { it in setOf("text", "hint", "longPressOptions") }) { "不支持的按键内容字段" }
        fun optionalString(key: String): String? = if (!content.has(key)) null else {
            val value = content.get(key)
            require(value is String) { "按键内容必须是文本" }
            value
        }
        val options = if (!content.has("longPressOptions")) null else content.getJSONArray("longPressOptions").let { array ->
            (0 until array.length()).map { index ->
                val value = array.get(index)
                require(value is String) { "长按选项必须是文本" }
                value
            }
        }
        KeyContent(optionalString("text"), optionalString("hint"), options)
    }

    internal fun parseObject(text: String): JSONObject = JsonReader(StringReader(text)).use { reader ->
        reader.isLenient = false
        val root = readValue(reader, 0)
        require(root is JSONObject && reader.peek() == JsonToken.END_DOCUMENT) { "备份必须是完整的 JSON 对象" }
        root
    }

    private fun readValue(reader: JsonReader, depth: Int): Any {
        require(depth <= 8) { "JSON 嵌套过深" }
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> JSONObject().apply {
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    require(!has(name)) { "JSON 包含重复字段" }
                    put(name, readValue(reader, depth + 1))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JSONArray().apply {
                reader.beginArray()
                while (reader.hasNext()) put(readValue(reader, depth + 1))
                reader.endArray()
            }
            JsonToken.STRING -> reader.nextString()
            JsonToken.NUMBER -> reader.nextString().let { number ->
                number.toIntOrNull() ?: number.toDouble().also { require(it.isFinite()) { "不支持非有限数值" } }
            }
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> { reader.nextNull(); JSONObject.NULL }
            else -> throw IllegalArgumentException("无效 JSON 内容")
        }
    }

    internal fun requireKeys(json: JSONObject, keys: Set<String>) {
        require(json.keys().asSequence().toSet() == keys) { "备份字段不完整或包含不支持的字段" }
    }
}
