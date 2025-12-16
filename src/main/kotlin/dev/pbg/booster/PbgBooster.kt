package dev.pbg.booster

import dev.pbg.core.async.PbgAsync
import dev.pbg.core.logging.PbgLog
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import java.util.concurrent.TimeUnit

/**
 * PBG Booster - Boost management system with boss bar support.
 */
object PbgBooster : ModInitializer {
    const val MOD_ID = "pbg-booster"
    
    override fun onInitialize() {
        PbgLog.info("booster", "PBG Booster initializing...")
        
        // Register command (must be done during mod initialization, not server start)
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            BoosterCommand.register(dispatcher)
        }
        
        // Register server lifecycle events
        ServerLifecycleEvents.SERVER_STARTED.register { server ->
            initializeServices(server)
        }
        
        ServerLifecycleEvents.SERVER_STOPPING.register { server ->
            cleanup(server)
        }
        
        // Register player connection events for boss bar management
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ ->
            val player = handler.player
            val bossBarManager = BoostBossBarManagerHolder.get()
            if (bossBarManager != null) {
                // Show all active boss bars to the joining player
                bossBarManager.showBossBarsToPlayer(player)
            }
        }
        
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ ->
            val player = handler.player
            val bossBarManager = BoostBossBarManagerHolder.get()
            if (bossBarManager != null) {
                // Hide all boss bars from the disconnecting player
                bossBarManager.hideBossBarsFromPlayer(player)
            }
        }
        
        PbgLog.info("booster", "PBG Booster initialized successfully")
    }
    
    private fun initializeServices(server: net.minecraft.server.MinecraftServer) {
        PbgLog.info("booster", "Initializing PBG Booster services...")
        
        // Initialize BoostBossBarManager
        val bossBarManager = BoostBossBarManager(server)
        BoostBossBarManagerHolder.init(bossBarManager)
        PbgLog.info("booster", "BoostBossBarManager initialized")
        
        // Register tick event for boss bar updates
        ServerTickEvents.END_SERVER_TICK.register { _ ->
            bossBarManager.tick()
        }
        
        // Restore boss bars for persisted boost events
        restoreBossBars(server, bossBarManager)
        
        PbgLog.info("booster", "PBG Booster services initialized")
    }
    
    private fun restoreBossBars(server: net.minecraft.server.MinecraftServer, bossBarManager: BoostBossBarManager) {
        // Schedule restoration after a delay to allow event system to restore persisted events
        PbgAsync.schedule(2, TimeUnit.SECONDS) {
            PbgAsync.runOnMain(server) {
                try {
                    val scheduler = dev.pbg.eventengine.scheduler.EventSchedulerHolder.get()
                    
                    if (scheduler != null) {
                        val activeInstances = scheduler.getActiveInstances()
                        
                        for (instance in activeInstances) {
                            try {
                                val definition = instance.definition
                                val instanceId = instance.instanceId
                                
                                val defType = definition.type
                                
                                if (defType.contains("boost", ignoreCase = true)) {
                                    val params = definition.parameters
                                    
                                    val durationSeconds = definition.lifecycle.durationSeconds
                                    
                                    val boostName = when {
                                        defType.contains("shiny", ignoreCase = true) -> "Shiny Boost"
                                        defType.contains("breeding", ignoreCase = true) -> "Breeding Boost"
                                        else -> "Boost"
                                    }
                                    
                                    val multiplier = when {
                                        defType.contains("shiny", ignoreCase = true) -> {
                                            (params["shinyRateMultiplier"] as? Number)?.toDouble() ?: 1.0
                                        }
                                        defType.contains("breeding", ignoreCase = true) -> {
                                            (params["breedingTimeMultiplier"] as? Number)?.toDouble() ?: 1.0
                                        }
                                        else -> 1.0
                                    }
                                    
                                    val scopeStr = params["scope"] as? String ?: "global"
                                    val scope = if (scopeStr == "global") BoostScope.GLOBAL else BoostScope.PLAYER
                                    
                                    val targetPlayerUuidStr = params["targetPlayer"] as? String
                                    val targetPlayerUuid = if (targetPlayerUuidStr != null) {
                                        try {
                                            java.util.UUID.fromString(targetPlayerUuidStr)
                                        } catch (e: Exception) {
                                            null
                                        }
                                    } else null
                                    
                                    // Calculate remaining time based on start tick
                                    val startTick = instance.startTick ?: instance.createdTick
                                    val currentTick = server.overworld.time
                                    val elapsedTicks = currentTick - startTick
                                    val totalTicks = durationSeconds * 20L
                                    val remainingTicks = (totalTicks - elapsedTicks).coerceAtLeast(0)
                                    
                                    // Only restore if there's time remaining
                                    if (remainingTicks > 0) {
                                        bossBarManager.createBossBar(
                                            boostId = instanceId,
                                            boostName = boostName,
                                            multiplier = multiplier,
                                            durationSeconds = durationSeconds,
                                            scope = scope,
                                            targetPlayerUuid = targetPlayerUuid,
                                            startTick = startTick
                                        )
                                        PbgLog.info("booster", "Restored boss bar for boost: $instanceId ($boostName x$multiplier, ${remainingTicks / 20}s remaining)")
                                    } else {
                                        PbgLog.debug("booster", "Skipping expired boost: $instanceId")
                                    }
                                }
                            } catch (e: Exception) {
                                PbgLog.debug("booster", "Failed to restore boss bar for instance: ${e.message}")
                            }
                        }
                    }
                } catch (e: Exception) {
                    PbgLog.warn("booster", "Failed to restore boss bars: ${e.message}")
                }
            }
        }
    }
    
    private fun cleanup(_server: net.minecraft.server.MinecraftServer) {
        PbgLog.info("booster", "Cleaning up PBG Booster...")
        BoostBossBarManagerHolder.get()?.removeAll()
        PbgLog.info("booster", "PBG Booster cleanup complete")
    }
}

