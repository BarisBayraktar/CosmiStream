package app.cosmistream.theme

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class AppTheme(
    val id: String,
    val name: String,
    val backgroundHex: String,
    val sidebarHex: String,
    val surfaceHex: String,
    val accentHex: String,
    val secondaryAccentHex: String,
    val textHex: String,
    val mutedTextHex: String,
    val builtIn: Boolean = false
) {
    init {
        require(id.isNotBlank()) { "Theme id must not be blank" }
        require(name.isNotBlank()) { "Theme name must not be blank" }
        validateHex(backgroundHex, "backgroundHex")
        validateHex(sidebarHex, "sidebarHex")
        validateHex(surfaceHex, "surfaceHex")
        validateHex(accentHex, "accentHex")
        validateHex(secondaryAccentHex, "secondaryAccentHex")
        validateHex(textHex, "textHex")
        validateHex(mutedTextHex, "mutedTextHex")
    }

    companion object {
        private val HEX_REGEX = Regex("""^#[0-9A-Fa-f]{6}$""")
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

        fun validateHex(value: String, field: String) {
            require(HEX_REGEX.matches(value.trim())) {
                "Invalid hex color for $field: $value (expected #RRGGBB)"
            }
        }

        const val DEFAULT_ID = "event-horizon"

        val BUILT_IN: List<AppTheme> = listOf(
            AppTheme(
                id = "event-horizon",
                name = "Event Horizon",
                backgroundHex = "#05060B",
                sidebarHex = "#0A0C14",
                surfaceHex = "#151925",
                accentHex = "#F0B44C",
                secondaryAccentHex = "#7C9CFF",
                textHex = "#F4F6FB",
                mutedTextHex = "#8C94A8",
                builtIn = true
            ),
            AppTheme(
                id = "cosmic-gold",
                name = "Cosmic Gold",
                backgroundHex = "#0A0D16",
                sidebarHex = "#0E1322",
                surfaceHex = "#151C2E",
                accentHex = "#D4A353",
                secondaryAccentHex = "#6092FF",
                textHex = "#F5F7FC",
                mutedTextHex = "#92A0BD",
                builtIn = true
            ),
            AppTheme(
                id = "cosmic-latte",
                name = "Cosmic Latte",
                backgroundHex = "#08070A",
                sidebarHex = "#0D0B0F",
                surfaceHex = "#171419",
                accentHex = "#FFF8E7",
                secondaryAccentHex = "#D8B98A",
                textHex = "#F7F4EC",
                mutedTextHex = "#9E9689",
                builtIn = true
            ),
            AppTheme(
                id = "nuvio-midnight",
                name = "Midnight Violet",
                backgroundHex = "#06070B",
                sidebarHex = "#0B0D14",
                surfaceHex = "#131622",
                accentHex = "#8B5CF6",
                secondaryAccentHex = "#38BDF8",
                textHex = "#F8FAFC",
                mutedTextHex = "#94A3B8",
                builtIn = true
            ),
            AppTheme(
                id = "stremio-deep",
                name = "Deep Indigo",
                backgroundHex = "#0F0D1F",
                sidebarHex = "#151330",
                surfaceHex = "#2A2838",
                accentHex = "#7B5BF5",
                secondaryAccentHex = "#22D3EE",
                textHex = "#FFFFFF",
                mutedTextHex = "#A9A6BF",
                builtIn = true
            ),
            AppTheme(
                id = "emerald-cinema",
                name = "Emerald Cinema",
                backgroundHex = "#081213",
                sidebarHex = "#0D1A1C",
                surfaceHex = "#142629",
                accentHex = "#34D399",
                secondaryAccentHex = "#60A5FA",
                textHex = "#F0FDF9",
                mutedTextHex = "#8FB3AC",
                builtIn = true
            ),
            AppTheme(
                id = "crimson-theater",
                name = "Crimson Theater",
                backgroundHex = "#120A0E",
                sidebarHex = "#1A0F14",
                surfaceHex = "#26161E",
                accentHex = "#F43F5E",
                secondaryAccentHex = "#FB923C",
                textHex = "#FFF1F2",
                mutedTextHex = "#B8959D",
                builtIn = true
            ),
            AppTheme(
                id = "red-giant",
                name = "Cosmic Epoch",
                backgroundHex = "#030306",
                sidebarHex = "#000000",
                surfaceHex = "#0B0C11",
                accentHex = "#9E1B32",
                secondaryAccentHex = "#D9A93E",
                textHex = "#F5F6FA",
                mutedTextHex = "#8E95A5",
                builtIn = true
            ),
            AppTheme(
                id = "oled-obsidian",
                name = "OLED Obsidian",
                backgroundHex = "#06070A",
                sidebarHex = "#0A0B0F",
                surfaceHex = "#13151B",
                accentHex = "#D4A353",
                secondaryAccentHex = "#6092FF",
                textHex = "#F8FAFC",
                mutedTextHex = "#94A3B8",
                builtIn = true
            ),
            AppTheme(
                id = "cosmic-light",
                name = "Cosmic Light",
                backgroundHex = "#FAF6EC",
                sidebarHex = "#F3ECDC",
                surfaceHex = "#FFFDF8",
                accentHex = "#B8842E",
                secondaryAccentHex = "#2563EB",
                textHex = "#0E1629",
                mutedTextHex = "#5A657D",
                builtIn = true
            )
        )

        fun toJson(theme: AppTheme): String = json.encodeToString(theme)

        fun fromJson(raw: String): AppTheme {
            val parsed = json.decodeFromString<AppTheme>(raw)
            return parsed.copy(builtIn = false)
        }
    }
}
