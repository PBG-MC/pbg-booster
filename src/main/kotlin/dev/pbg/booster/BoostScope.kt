package dev.pbg.booster

/**
 * Scope of a boost - either global (all players) or player-specific.
 */
enum class BoostScope {
    GLOBAL,
    PLAYER;
    
    companion object {
        /**
         * Parse scope from string (case-insensitive).
         */
        fun fromString(value: String): BoostScope? {
            return when (value.lowercase()) {
                "global", "g", "all" -> GLOBAL
                "player", "p", "single" -> PLAYER
                else -> null
            }
        }
    }
}

