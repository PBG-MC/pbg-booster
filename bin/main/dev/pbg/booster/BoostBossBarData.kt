package dev.pbg.booster

import net.minecraft.entity.boss.ServerBossBar
import java.util.UUID

/**
 * Data class holding information about an active boost boss bar.
 */
data class BoostBossBarData(
    val bossBar: ServerBossBar,
    val boostId: String,
    val boostName: String,
    val multiplier: Double,
    val startTick: Long,
    val durationTicks: Long,
    val scope: BoostScope,
    val targetPlayerUuid: UUID?
) {
    /**
     * Get remaining ticks for this boost.
     */
    fun getRemainingTicks(currentTick: Long): Long {
        val elapsed = currentTick - startTick
        return (durationTicks - elapsed).coerceAtLeast(0)
    }
    
    /**
     * Get progress (0.0 to 1.0) for this boost.
     */
    fun getProgress(currentTick: Long): Float {
        if (durationTicks <= 0) return 0f
        val remaining = getRemainingTicks(currentTick)
        return (remaining.toFloat() / durationTicks.toFloat()).coerceIn(0f, 1f)
    }
    
    /**
     * Check if boost has expired.
     */
    fun isExpired(currentTick: Long): Boolean {
        return getRemainingTicks(currentTick) <= 0
    }
}

