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
        targetPlayerUuid: UUID? = null,
        startTick: Long? = null
    ) {
        val durationTicks = durationSeconds * 20L
        val actualStartTick = startTick ?: server.overworld.time
        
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
            startTick = actualStartTick,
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
        try {
            val currentTick = server.overworld.time
            
            // Get active event instances to sync with
            val activeInstanceIds = try {
                val scheduler = dev.pbg.eventengine.scheduler.EventSchedulerHolder.get()
                scheduler?.getActiveInstances()?.map { it.instanceId }?.toSet() ?: emptySet()
            } catch (e: Exception) {
                PbgLog.debug("booster", "Could not get active instances: ${e.message}")
                emptySet()
            }
            
            // Update existing boss bars and remove expired ones
            val expiredBoosts = mutableListOf<String>()
            
            for ((boostId, data) in activeBossBars) {
                try {
                    // Check if event instance still exists in scheduler
                    if (!activeInstanceIds.contains(boostId)) {
                        // Event was ended externally, remove boss bar
                        expiredBoosts.add(boostId)
                        continue
                    }
                    
                    if (data.isExpired(currentTick)) {
                        expiredBoosts.add(boostId)
                    } else {
                        updateBossBar(data, currentTick)
                    }
                } catch (e: Exception) {
                    PbgLog.warn("booster", "Error updating boss bar $boostId: ${e.message}")
                }
            }
            
            // Remove expired boss bars
            for (boostId in expiredBoosts) {
                removeBossBar(boostId)
            }
            
            // Add new players to global boss bars
            for ((_, data) in activeBossBars) {
                if (data.scope == BoostScope.GLOBAL) {
                    try {
                        // Add any new players that joined
                        for (player in server.playerManager.playerList) {
                            if (!data.bossBar.players.contains(player)) {
                                data.bossBar.addPlayer(player)
                            }
                        }
                    } catch (e: Exception) {
                        PbgLog.warn("booster", "Error adding players to global boss bar: ${e.message}")
                    }
                }
            }
        } catch (e: Exception) {
            PbgLog.error("booster", e, "Error in boss bar tick: ${e.message}")
        }
    }
    
    /**
     * Update a single boss bar's progress and title.
     */
    private fun updateBossBar(data: BoostBossBarData, currentTick: Long) {
        try {
            val progress = data.getProgress(currentTick).coerceIn(0f, 1f)
            data.bossBar.setPercent(progress)
            
            // Update title with remaining time
            val remainingTicks = data.getRemainingTicks(currentTick)
            val remainingSeconds = (remainingTicks / 20).coerceAtLeast(0)
            val hours = remainingSeconds / 3600
            val minutes = (remainingSeconds % 3600) / 60
            val seconds = remainingSeconds % 60
            
            val timeString = when {
                hours > 0 -> String.format("%dh:%02dm:%02ds", hours, minutes, seconds)
                minutes > 0 -> String.format("%dm:%02ds", minutes, seconds)
                else -> "${remainingSeconds}s"
            }
            
            val title = Text.literal("${data.boostName} x${data.multiplier} ($timeString)")
                .formatted(Formatting.BOLD)
            data.bossBar.setName(title)
        } catch (e: Exception) {
            PbgLog.warn("booster", "Error updating boss bar ${data.boostId}: ${e.message}")
        }
    }
    
    /**
     * Remove a boss bar.
     */
    fun removeBossBar(boostId: String) {
        try {
            val data = activeBossBars.remove(boostId)
            if (data != null) {
                data.bossBar.clearPlayers()
                PbgLog.info("booster", "Removed boss bar for boost: $boostId")
            }
        } catch (e: Exception) {
            PbgLog.warn("booster", "Error removing boss bar $boostId: ${e.message}")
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
    
    /**
     * Show all active boss bars to a player (called when player joins).
     */
    fun showBossBarsToPlayer(player: ServerPlayerEntity) {
        for ((_, data) in activeBossBars) {
            try {
                when (data.scope) {
                    BoostScope.GLOBAL -> {
                        // Add player to global boss bars
                        if (!data.bossBar.players.contains(player)) {
                            data.bossBar.addPlayer(player)
                        }
                    }
                    BoostScope.PLAYER -> {
                        // Add player if they're the target
                        if (data.targetPlayerUuid == player.uuid) {
                            if (!data.bossBar.players.contains(player)) {
                                data.bossBar.addPlayer(player)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                PbgLog.warn("booster", "Failed to show boss bar to player ${player.name.string}: ${e.message}")
            }
        }
    }
    
    /**
     * Hide all boss bars from a player (called when player disconnects).
     */
    fun hideBossBarsFromPlayer(player: ServerPlayerEntity) {
        for ((_, data) in activeBossBars) {
            try {
                if (data.bossBar.players.contains(player)) {
                    data.bossBar.removePlayer(player)
                }
            } catch (e: Exception) {
                PbgLog.warn("booster", "Failed to hide boss bar from player ${player.name.string}: ${e.message}")
            }
        }
    }
    
    /**
     * Extend the duration of a boss bar.
     */
    fun extendBossBar(boostId: String, extensionSeconds: Int) {
        val data = activeBossBars[boostId] ?: return
        // Update durationTicks to include extension
        val extensionTicks = extensionSeconds * 20L
        val newData = data.copy(durationTicks = data.durationTicks + extensionTicks)
        activeBossBars[boostId] = newData
        PbgLog.info("booster", "Extended boss bar $boostId by $extensionSeconds seconds")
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

