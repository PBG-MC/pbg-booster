package dev.pbg.booster

import dev.pbg.core.logging.PbgLog
import net.minecraft.server.MinecraftServer
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.entity.boss.BossBar
import net.minecraft.entity.boss.ServerBossBar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages boss bars for active boosts.
 * Updates boss bars every server tick to show remaining time.
 */
class BoostBossBarManager(
    private val server: MinecraftServer
) {
    private val activeBossBars = ConcurrentHashMap<String, BoostBossBarData>()
    
    /**
     * Create a new boss bar for a boost.
     */
    fun createBossBar(
        boostId: String,
        boostName: String,
        multiplier: Double,
        durationSeconds: Int,
        scope: BoostScope,
        targetPlayerUuid: UUID? = null
    ) {
        val durationTicks = durationSeconds * 20L
        val startTick = server.overworld.time
        
        // Determine color based on boost type
        val color = when {
            boostName.lowercase().contains("shiny") -> BossBar.Color.YELLOW
            boostName.lowercase().contains("breeding") -> BossBar.Color.BLUE
            else -> BossBar.Color.PURPLE
        }
        
        // Create boss bar
        val title = Text.literal("$boostName x${multiplier}").formatted(Formatting.BOLD)
        val bossBar = ServerBossBar(
            title,
            color,
            BossBar.Style.PROGRESS
        )
        bossBar.setPercent(1.0f)
        bossBar.setVisible(true)
        
        // Add players based on scope
        when (scope) {
            BoostScope.GLOBAL -> {
                // Add all online players
                for (player in server.playerManager.playerList) {
                    bossBar.addPlayer(player)
                }
            }
            BoostScope.PLAYER -> {
                // Add only target player
                targetPlayerUuid?.let { uuid ->
                    val player = server.playerManager.getPlayer(uuid)
                    if (player != null) {
                        bossBar.addPlayer(player)
                    } else {
                        PbgLog.warn("booster", "Target player not found for boost $boostId: $uuid")
                    }
                }
            }
        }
        
        // Store boss bar data
        val data = BoostBossBarData(
            bossBar = bossBar,
            boostId = boostId,
            boostName = boostName,
            multiplier = multiplier,
            startTick = startTick,
            durationTicks = durationTicks,
            scope = scope,
            targetPlayerUuid = targetPlayerUuid
        )
        
        activeBossBars[boostId] = data
        PbgLog.info("booster", "Created boss bar for boost: $boostId ($boostName x$multiplier)")
    }
    
    /**
     * Update all active boss bars (called every server tick).
     */
    fun tick() {
        val currentTick = server.overworld.time
        
        // Update existing boss bars and remove expired ones
        val expiredBoosts = mutableListOf<String>()
        
        for ((boostId, data) in activeBossBars) {
            if (data.isExpired(currentTick)) {
                expiredBoosts.add(boostId)
            } else {
                updateBossBar(data, currentTick)
            }
        }
        
        // Remove expired boss bars
        for (boostId in expiredBoosts) {
            removeBossBar(boostId)
        }
        
        // Add new players to global boss bars
        for ((_, data) in activeBossBars) {
            if (data.scope == BoostScope.GLOBAL) {
                // Add any new players that joined
                for (player in server.playerManager.playerList) {
                    if (!data.bossBar.players.contains(player)) {
                        data.bossBar.addPlayer(player)
                    }
                }
            }
        }
    }
    
    /**
     * Update a single boss bar's progress and title.
     */
    private fun updateBossBar(data: BoostBossBarData, currentTick: Long) {
        val progress = data.getProgress(currentTick)
        data.bossBar.setPercent(progress)
        
        // Update title with remaining time
        val remainingTicks = data.getRemainingTicks(currentTick)
        val remainingSeconds = remainingTicks / 20
        val minutes = remainingSeconds / 60
        val seconds = remainingSeconds % 60
        
        val timeString = if (minutes > 0) {
            String.format("%d:%02d", minutes, seconds)
        } else {
            "${remainingSeconds}s"
        }
        
        val title = Text.literal("${data.boostName} x${data.multiplier} ($timeString)")
            .formatted(Formatting.BOLD)
        data.bossBar.setName(title)
    }
    
    /**
     * Remove a boss bar.
     */
    fun removeBossBar(boostId: String) {
        val data = activeBossBars.remove(boostId)
        if (data != null) {
            data.bossBar.clearPlayers()
            PbgLog.info("booster", "Removed boss bar for boost: $boostId")
        }
    }
    
    /**
     * Remove all boss bars (cleanup on shutdown).
     */
    fun removeAll() {
        for (boostId in activeBossBars.keys.toList()) {
            removeBossBar(boostId)
        }
    }
    
    /**
     * Check if a boost has an active boss bar.
     */
    fun hasBossBar(boostId: String): Boolean {
        return activeBossBars.containsKey(boostId)
    }
}

/**
 * Holder for BoostBossBarManager instance.
 */
object BoostBossBarManagerHolder {
    @Volatile
    var instance: BoostBossBarManager? = null
        private set
    
    fun init(manager: BoostBossBarManager) {
        instance = manager
    }
    
    fun get(): BoostBossBarManager? = instance
}

