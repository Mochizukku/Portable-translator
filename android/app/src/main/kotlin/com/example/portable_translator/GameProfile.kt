package com.example.portable_translator

import org.json.JSONObject

data class GameProfile(
    val packageName: String = "",
    val sourceLang: String = "zh",
    val ocrScript: String = "chinese",
    val captureMode: String = "full",
    val glossary: Map<String, String> = emptyMap()
) {
    companion object {
        fun fromJson(json: String): GameProfile {
            return runCatching {
                val obj = JSONObject(json)
                val sourceLang = obj.optString("sourceLang", "zh").ifBlank { "zh" }
                val defaultScript = scriptForLang(sourceLang)
                val ocrScript = obj.optString("ocrScript", defaultScript).ifBlank { defaultScript }
                val captureMode = obj.optString("captureMode", "full").ifBlank { "full" }

                val glossaryMap = linkedMapOf<String, String>()
                val glossaryObj = obj.optJSONObject("glossary")
                if (glossaryObj != null) {
                    val keys = glossaryObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = glossaryObj.optString(key, "")
                        if (key.isNotBlank() && value.isNotBlank()) {
                            glossaryMap[key] = value
                        }
                    }
                }

                GameProfile(
                    packageName = obj.optString("packageName", ""),
                    sourceLang = sourceLang,
                    ocrScript = ocrScript,
                    captureMode = captureMode,
                    glossary = glossaryMap
                )
            }.getOrDefault(GameProfile())
        }

        fun scriptForLang(lang: String): String = when (lang) {
            "zh" -> "chinese"
            "ja" -> "japanese"
            else -> "latin"
        }
    }
}
