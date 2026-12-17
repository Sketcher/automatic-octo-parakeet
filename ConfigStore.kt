package sk.colaakcie.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import sk.colaakcie.app.model.AppConfig
import sk.colaakcie.app.model.SourceConfig

class ConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("cola_akcie_config_v1", Context.MODE_PRIVATE)

    fun load(): AppConfig {
        val raw = prefs.getString("config_json", null) ?: return AppConfig()
        return runCatching {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("sources")
            val sources = mutableListOf<SourceConfig>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        sources.add(
                            SourceConfig(
                                id = obj.optString("id", "src-$i"),
                                name = obj.optString("name", "Zdroj ${i + 1}"),
                                url = url,
                                itemSelector = obj.optString("itemSelector", "").trim().ifEmpty { null },
                                enabled = obj.optBoolean("enabled", true),
                            ),
                        )
                    }
                }
            }
            AppConfig(
                sources = if (sources.isEmpty()) AppConfig.defaultSources() else sources,
                maxPagesPerSource = root.optInt("maxPagesPerSource", 15).coerceIn(1, 30),
                requireValidFrom = root.optBoolean("requireValidFrom", false),
                ocrEnabled = root.optBoolean("ocrEnabled", true),
            )
        }.getOrElse { AppConfig() }
    }

    fun save(config: AppConfig) {
        val arr = JSONArray()
        for (src in config.sources) {
            arr.put(
                JSONObject().apply {
                    put("id", src.id)
                    put("name", src.name)
                    put("url", src.url.trim())
                    put("itemSelector", src.itemSelector ?: "")
                    put("enabled", src.enabled)
                },
            )
        }
        val root = JSONObject().apply {
            put("sources", arr)
            put("maxPagesPerSource", config.maxPagesPerSource.coerceIn(1, 30))
            put("requireValidFrom", config.requireValidFrom)
            put("ocrEnabled", config.ocrEnabled)
        }
        prefs.edit().putString("config_json", root.toString()).apply()
    }
}
