package com.sohail.sift.domain

import com.sohail.sift.data.model.AppLockDelay
import com.sohail.sift.data.model.ThemePreference
import com.sohail.sift.data.model.ThemeSkin
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.data.model.UserSettings
import java.util.Locale

/**
 * Offline backup file for Sift decisions and settings. Pure Kotlin JSON, no Android dependencies.
 */
object BackupCodec {

    const val FORMAT = "sift-backup"
    const val VERSION = 3

    data class Backup(
        val decisions: Map<Long, TriageDecision>,
        val settings: UserSettings,
        val protectedIds: Set<Long> = emptySet(),
        val smartCollections: List<SmartCollection> = emptyList()
    )

    fun encode(
        decisions: Map<Long, TriageDecision>,
        settings: UserSettings,
        protectedIds: Set<Long> = emptySet(),
        smartCollections: List<SmartCollection> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"format\": \"").append(FORMAT).append("\",\n")
        sb.append("  \"version\": ").append(VERSION).append(",\n")
        sb.append("  \"protectedIds\": [")
        sb.append(protectedIds.sorted().joinToString(", "))
        sb.append("],\n")
        sb.append("  \"decisions\": {")
        val sorted = decisions.entries.sortedBy { it.key }
        sorted.forEachIndexed { index, entry ->
            if (index > 0) sb.append(",")
            sb.append("\n    \"").append(entry.key).append("\": \"")
                .append(entry.value.name).append("\"")
        }
        if (sorted.isNotEmpty()) sb.append("\n  ")
        sb.append("},\n")
        sb.append("  \"smartCollections\": [")
        smartCollections.forEachIndexed { index, collection ->
            if (index > 0) sb.append(",")
            sb.append("\n    {\"name\": ").append(quoteString(collection.name))
                .append(", \"query\": ").append(quoteString(collection.query))
                .append(", \"createdAtMs\": ").append(collection.createdAtMs).append("}")
        }
        if (smartCollections.isNotEmpty()) sb.append("\n  ")
        sb.append("],\n")
        sb.append("  \"settings\": {\n")

        val fields = mutableListOf<String>()
        fun field(name: String, value: String) {
            fields.add("    \"$name\": $value")
        }
        fun quote(value: String?): String = if (value == null) "null" else quoteString(value)

        field("swapLeftRight", settings.swapLeftRight.toString())
        field("hapticsEnabled", settings.hapticsEnabled.toString())
        field("autoplayVideos", settings.autoplayVideos.toString())
        field("showFilmstrip", settings.showFilmstrip.toString())
        field("themePreference", quote(settings.themePreference.name))
        field("useDynamicColor", settings.useDynamicColor.toString())
        field("savedAlbums", settings.savedAlbums.joinToString(", ", "[", "]") { quoteString(it) })
        field("protectedFolders", settings.protectedFolders.sorted().joinToString(", ", "[", "]") { quoteString(it) })
        field("screenshotIndexEnabled", settings.screenshotIndexEnabled.toString())
        field("preferenceLearningEnabled", settings.preferenceLearningEnabled.toString())
        field("preferenceResetAtMs", settings.preferenceResetAtMs.toString())
        field("radarEnabled", settings.radarEnabled.toString())
        field("radarBaselineAtMs", settings.radarBaselineAtMs.toString())
        field("moveWhenSavingToAlbum", settings.moveWhenSavingToAlbum.toString())
        field("quickCornerLeftAlbum", quote(settings.quickCornerLeftAlbum))
        field("quickCornerRightAlbum", quote(settings.quickCornerRightAlbum))
        field("stripExifOnShare", settings.stripExifOnShare.toString())
        field("swipeSoundsEnabled", settings.swipeSoundsEnabled.toString())
        field("shakeToShuffleEnabled", settings.shakeToShuffleEnabled.toString())
        field("voiceSwipeEnabled", settings.voiceSwipeEnabled.toString())
        field("themeSkin", quote(settings.themeSkin.name))
        field("appLockEnabled", settings.appLockEnabled.toString())
        field("blockScreenshots", settings.blockScreenshots.toString())
        field("weeklyGoal", settings.weeklyGoal.toString())
        field("appLockDelay", quote(settings.appLockDelay.name))
        val covers = settings.albumLastSavedUris.entries.joinToString(", ", "{", "}") {
            "${quoteString(it.key)}: ${quoteString(it.value)}"
        }
        field("albumLastSavedUris", covers)
        sb.append(fields.joinToString(",\n"))
        sb.append("\n  }\n}\n")
        return sb.toString()
    }

    fun decode(json: String): Backup? = runCatching {
        val root = JsonParser(json).parse() as? Map<*, *> ?: return null
        if (root["format"] != FORMAT) return null
        val version = (root["version"] as? Number)?.toInt() ?: return null
        if (version < 1 || version > VERSION) return null

        val protectedIds = (root["protectedIds"] as? List<*>)
            ?.mapNotNull { entry ->
                when (entry) {
                    is Number -> entry.toLong()
                    is String -> entry.toLongOrNull()
                    else -> null
                }
            }
            ?.toSet()
            ?: emptySet()

        val smartCollections = (root["smartCollections"] as? List<*>)
            ?.mapNotNull { rawEntry ->
                val entry = rawEntry as? Map<*, *> ?: return@mapNotNull null
                val query = (entry["query"] as? String)?.trim().orEmpty()
                if (query.isEmpty()) return@mapNotNull null
                val name = (entry["name"] as? String)?.trim().orEmpty().ifEmpty { query.take(48) }
                val created = (entry["createdAtMs"] as? Number)?.toLong() ?: 0L
                SmartCollection(id = 0L, name = name, query = query, createdAtMs = created)
            }
            ?.distinctBy { it.query.lowercase(Locale.ROOT) }
            ?.take(25)
            ?: emptyList()

        val decisionsRaw = root["decisions"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
        val decisions = HashMap<Long, TriageDecision>()
        for ((rawKey, rawValue) in decisionsRaw) {
            val id = rawKey?.toString()?.toLongOrNull() ?: continue
            val decision = runCatching { TriageDecision.valueOf(rawValue?.toString().orEmpty()) }
                .getOrNull() ?: continue
            decisions[id] = decision
        }

        val raw = root["settings"] as? Map<*, *> ?: return null
        val defaults = UserSettings()
        fun bool(key: String, fallback: Boolean): Boolean = raw[key] as? Boolean ?: fallback
        fun int(key: String, fallback: Int): Int = (raw[key] as? Number)?.toInt() ?: fallback
        fun long(key: String, fallback: Long): Long = (raw[key] as? Number)?.toLong() ?: fallback
        fun enumOr(key: String, fallback: String): String = raw[key] as? String ?: fallback
        fun corner(key: String, fallback: String?): String? {
            if (!raw.containsKey(key)) return fallback
            val value = raw[key] as? String ?: return null
            return AlbumSanitizer.sanitizeAlbumName(value).ifEmpty { null }
        }

        val savedAlbums = (raw["savedAlbums"] as? List<*>)
            ?.mapNotNull { it as? String }
            ?.map { AlbumSanitizer.sanitizeAlbumName(it) }
            ?.filter { it.isNotEmpty() }
            ?.distinctBy { it.lowercase(Locale.ROOT) }
            ?.ifEmpty { null }
            ?: defaults.savedAlbums
        val protectedFolders = (raw["protectedFolders"] as? List<*>)
            ?.mapNotNull { it as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: defaults.protectedFolders
        val covers = LinkedHashMap<String, String>()
        (raw["albumLastSavedUris"] as? Map<*, *>)?.forEach { (k, v) ->
            val key = AlbumSanitizer.sanitizeAlbumName(k?.toString().orEmpty()).lowercase(Locale.ROOT)
            val uri = v as? String
            if (key.isNotEmpty() && !uri.isNullOrBlank()) covers[key] = uri
        }

        val settings = UserSettings(
            swapLeftRight = bool("swapLeftRight", defaults.swapLeftRight),
            hapticsEnabled = bool("hapticsEnabled", defaults.hapticsEnabled),
            autoplayVideos = bool("autoplayVideos", defaults.autoplayVideos),
            showFilmstrip = bool("showFilmstrip", defaults.showFilmstrip),
            themePreference = runCatching {
                ThemePreference.valueOf(enumOr("themePreference", defaults.themePreference.name))
            }.getOrDefault(defaults.themePreference),
            useDynamicColor = bool("useDynamicColor", defaults.useDynamicColor),
            savedAlbums = savedAlbums,
            moveWhenSavingToAlbum = bool("moveWhenSavingToAlbum", defaults.moveWhenSavingToAlbum),
            quickCornerLeftAlbum = corner("quickCornerLeftAlbum", defaults.quickCornerLeftAlbum),
            quickCornerRightAlbum = corner("quickCornerRightAlbum", defaults.quickCornerRightAlbum),
            stripExifOnShare = bool("stripExifOnShare", defaults.stripExifOnShare),
            swipeSoundsEnabled = bool("swipeSoundsEnabled", defaults.swipeSoundsEnabled),
            shakeToShuffleEnabled = bool("shakeToShuffleEnabled", defaults.shakeToShuffleEnabled),
            voiceSwipeEnabled = bool("voiceSwipeEnabled", defaults.voiceSwipeEnabled),
            themeSkin = runCatching {
                ThemeSkin.valueOf(enumOr("themeSkin", defaults.themeSkin.name))
            }.getOrDefault(defaults.themeSkin),
            appLockEnabled = bool("appLockEnabled", defaults.appLockEnabled),
            blockScreenshots = bool("blockScreenshots", defaults.blockScreenshots),
            weeklyGoal = int("weeklyGoal", defaults.weeklyGoal).coerceIn(10, 500),
            appLockDelay = runCatching {
                AppLockDelay.valueOf(enumOr("appLockDelay", defaults.appLockDelay.name))
            }.getOrDefault(defaults.appLockDelay),
            albumLastSavedUris = covers,
            protectedFolders = protectedFolders,
            screenshotIndexEnabled = bool("screenshotIndexEnabled", defaults.screenshotIndexEnabled),
            preferenceLearningEnabled = bool("preferenceLearningEnabled", defaults.preferenceLearningEnabled),
            preferenceResetAtMs = long("preferenceResetAtMs", defaults.preferenceResetAtMs).coerceAtLeast(0L),
            radarEnabled = bool("radarEnabled", defaults.radarEnabled),
            radarBaselineAtMs = long("radarBaselineAtMs", defaults.radarBaselineAtMs).coerceAtLeast(0L)
        )
        Backup(
            decisions = decisions,
            settings = settings,
            protectedIds = protectedIds,
            smartCollections = smartCollections
        )
    }.getOrNull()

    private fun quoteString(value: String): String {
        val sb = StringBuilder("\"")
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private class JsonParser(private val text: String) {
        private var pos = 0

        fun parse(): Any? {
            val value = readValue()
            skipWhitespace()
            require(pos == text.length) { "Trailing data" }
            return value
        }

        private fun readValue(): Any? {
            skipWhitespace()
            require(pos < text.length) { "Unexpected end" }
            return when (val ch = text[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> if (ch == '-' || ch.isDigit()) readNumber() else error("Unexpected char $ch")
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') { pos++; return map }
            while (true) {
                skipWhitespace()
                require(peek() == '"') { "Expected key" }
                val key = readString()
                skipWhitespace()
                require(peek() == ':') { "Expected colon" }
                pos++
                map[key] = readValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> error("Expected , or }")
                }
            }
        }

        private fun readArray(): List<Any?> {
            pos++
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') { pos++; return list }
            while (true) {
                list.add(readValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> error("Expected , or ]")
                }
            }
        }

        private fun readString(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (pos < text.length) {
                val ch = text[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < text.length) { "Bad escape" }
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= text.length) { "Bad unicode escape" }
                                val code = text.substring(pos, pos + 4).toInt(16)
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> error("Bad escape $esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated string")
        }

        private fun readNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < text.length && text[pos].isDigit()) pos++
            var isFloat = false
            if (pos < text.length && text[pos] == '.') {
                isFloat = true
                pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            val raw = text.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }

        private fun expect(word: String) {
            require(text.startsWith(word, pos)) { "Expected $word" }
            pos += word.length
        }

        private fun peek(): Char? = text.getOrNull(pos)

        private fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }
    }
}
