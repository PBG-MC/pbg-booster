package dev.pbg.booster

import dev.pbg.core.logging.PbgLog
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents

/**
 * PBG Booster - Boost management system with boss bar support.
 */
object PbgBooster : ModInitializer {
    const val MOD_ID = "pbg-booster"
    
    override fun onInitialize() {
        PbgLog.info("booster", "PBG Booster initializing...")
        
        // Register server lifecycle events
        ServerLifecycleEvents.SERVER_STARTED.register { server ->
            initializeServices(server)
        }
        
        ServerLifecycleEvents.SERVER_STOPPING.register { server ->
            cleanup(server)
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
        
        // Register command
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            BoosterCommand.register(dispatcher)
        }
        
        PbgLog.info("booster", "PBG Booster services initialized")
    }
    
    private fun cleanup(_server: net.minecraft.server.MinecraftServer) {
        PbgLog.info("booster", "Cleaning up PBG Booster...")
        BoostBossBarManagerHolder.get()?.removeAll()
        PbgLog.info("booster", "PBG Booster cleanup complete")
    }
}

