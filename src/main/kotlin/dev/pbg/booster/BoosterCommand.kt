package dev.pbg.booster

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import dev.pbg.core.logging.PbgLog
import dev.pbg.core.permissions.PermissionServiceHolder
import dev.pbg.core.placeholders.PlaceholderContext
import dev.pbg.core.placeholders.PlaceholderServiceHolder
import dev.pbg.eventengine.model.EndReason
import dev.pbg.eventengine.model.EventDefinition
import dev.pbg.eventengine.model.EventLifecycle
import dev.pbg.eventengine.model.EventSchedule
import dev.pbg.eventengine.registry.EventRegistryHolder
import dev.pbg.eventengine.scheduler.EventSchedulerHolder
import net.minecraft.server.command.CommandManager.argument
import net.minecraft.server.command.CommandManager.literal
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.text.Text
import java.util.UUID

/**
 * Command for managing boost events with boss bars.
 * Commands:
 *   /booster start <type> <multiplier> <time> <timeUnits> [scope] [player]
 *   /booster stop [boostId]
 *   /booster extend <boostId> <time> <timeUnits>
 *   /booster list
 *   /booster status
 * 
 * Note: Boosts of the same type can stack (multiple active boosts will use the best multiplier).
 */
object BoosterCommand {
    
    fun register(dispatcher: CommandDispatcher<ServerCommandSource>) {
        dispatcher.register(
            literal("booster")
                .requires { source ->
                    // Allow if permission service is not available, or if user has permission
                    val permissionService = PermissionServiceHolder.get()
                    permissionService == null || permissionService.hasPermission(source, "pbg.booster.use")
                }
                .then(literal("start")
                    .then(argument("type", StringArgumentType.string())
                        .suggests { _, builder ->
                            builder.suggest("shiny")
                            builder.suggest("breeding")
                            builder.suggest("breedingtime")
                            builder.suggest("hatchtime")
                            java.util.concurrent.CompletableFuture.completedFuture(builder.build())
                        }
                        .then(argument("multiplier", DoubleArgumentType.doubleArg(0.1, 10.0))
                            .then(argument("time", IntegerArgumentType.integer(1))
                                .then(argument("timeUnits", StringArgumentType.string())
                                    .suggests { _, builder ->
                                        builder.suggest("seconds")
                                        builder.suggest("minutes")
                                        builder.suggest("hours")
                                        builder.suggest("s")
                                        builder.suggest("m")
                                        builder.suggest("h")
                                        java.util.concurrent.CompletableFuture.completedFuture(builder.build())
                                    }
                                    .executes { ctx ->
                                        executeBoost(
                                            ctx,
                                            StringArgumentType.getString(ctx, "type"),
                                            DoubleArgumentType.getDouble(ctx, "multiplier"),
                                            IntegerArgumentType.getInteger(ctx, "time"),
                                            StringArgumentType.getString(ctx, "timeUnits"),
                                            null,
                                            null
                                        )
                                    }
                                    .then(argument("scope", StringArgumentType.string())
                                        .suggests { _, builder ->
                                            builder.suggest("global")
                                            builder.suggest("player")
                                            java.util.concurrent.CompletableFuture.completedFuture(builder.build())
                                        }
                                        .executes { ctx ->
                                            val scopeStr = StringArgumentType.getString(ctx, "scope")
                                            executeBoost(
                                                ctx,
                                                StringArgumentType.getString(ctx, "type"),
                                                DoubleArgumentType.getDouble(ctx, "multiplier"),
                                                IntegerArgumentType.getInteger(ctx, "time"),
                                                StringArgumentType.getString(ctx, "timeUnits"),
                                                scopeStr,
                                                null
                                            )
                                        }
                                        .then(argument("player", StringArgumentType.string())
                                            .suggests { ctx, builder ->
                                                val source = ctx.source
                                                if (source.server != null) {
                                                    for (player in source.server.playerManager.playerList) {
                                                        builder.suggest(player.name.string)
                                                    }
                                                }
                                                java.util.concurrent.CompletableFuture.completedFuture(builder.build())
                                            }
                                            .executes { ctx ->
                                                executeBoost(
                                                    ctx,
                                                    StringArgumentType.getString(ctx, "type"),
                                                    DoubleArgumentType.getDouble(ctx, "multiplier"),
                                                    IntegerArgumentType.getInteger(ctx, "time"),
                                                    StringArgumentType.getString(ctx, "timeUnits"),
                                                    StringArgumentType.getString(ctx, "scope"),
                                                    StringArgumentType.getString(ctx, "player")
                                                )
                                            }
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
                .then(literal("stop")
                    .executes { ctx -> stopAllBoosts(ctx) }
                    .then(argument("boostId", StringArgumentType.string())
                        .suggests { ctx, builder ->
                            val source = ctx.source
                            val scheduler = EventSchedulerHolder.get()
                            if (scheduler != null) {
                                val activeInstances = scheduler.getActiveInstances()
                                val boostInstances = activeInstances.filter { 
                                    it.eventId.contains("boost", ignoreCase = true) || 
                                    it.definition.type.contains("boost", ignoreCase = true)
                                }
                                for (instance in boostInstances) {
                                    builder.suggest(instance.instanceId)
                                    builder.suggest(instance.eventId)
                                }
                            }
                            java.util.concurrent.CompletableFuture.completedFuture(builder.build())
                        }
                        .executes { ctx -> 
                            stopBoost(ctx, StringArgumentType.getString(ctx, "boostId"))
                        }
                    )
                )
                .then(literal("list")
                    .executes { ctx -> listActiveBoosts(ctx) }
                )
                .then(literal("status")
                    .executes { ctx -> showBoostStatus(ctx) }
                )
                .then(literal("extend")
                    .then(argument("boostId", StringArgumentType.string())
                        .suggests { ctx, builder ->
                            val source = ctx.source
                            val scheduler = EventSchedulerHolder.get()
                            if (scheduler != null) {
                                val activeInstances = scheduler.getActiveInstances()
                                val boostInstances = activeInstances.filter { 
                                    it.eventId.contains("boost", ignoreCase = true) || 
                                    it.definition.type.contains("boost", ignoreCase = true)
                                }
                                for (instance in boostInstances) {
                                    builder.suggest(instance.instanceId)
                                    builder.suggest(instance.eventId)
                                }
                            }
                            java.util.concurrent.CompletableFuture.completedFuture(builder.build())
                        }
                        .then(argument("time", IntegerArgumentType.integer(1))
                            .then(argument("timeUnits", StringArgumentType.string())
                                .suggests { _, builder ->
                                    builder.suggest("seconds")
                                    builder.suggest("minutes")
                                    builder.suggest("hours")
                                    builder.suggest("s")
                                    builder.suggest("m")
                                    builder.suggest("h")
                                    java.util.concurrent.CompletableFuture.completedFuture(builder.build())
                                }
                                .executes { ctx ->
                                    extendBoost(
                                        ctx,
                                        StringArgumentType.getString(ctx, "boostId"),
                                        IntegerArgumentType.getInteger(ctx, "time"),
                                        StringArgumentType.getString(ctx, "timeUnits")
                                    )
                                }
                            )
                        )
                    )
                )
        )
    }
    
    private fun executeBoost(
        ctx: CommandContext<ServerCommandSource>,
        type: String,
        multiplier: Double,
        time: Int,
        timeUnits: String,
        scopeStr: String?,
        playerName: String?
    ): Int {
        val source = ctx.source
        val scheduler = EventSchedulerHolder.get()
        val registry = EventRegistryHolder.get()
        val placeholderService = PlaceholderServiceHolder.get()
        val bossBarManager = BoostBossBarManagerHolder.get()
        
        if (scheduler == null || registry == null) {
            val errorMsg = placeholderService?.parseText(
                "<red>Event system not initialized!</red>",
                PlaceholderContext()
            ) ?: Text.literal("Event system not initialized!")
            source.sendError(errorMsg)
            return 0
        }
        
        // Validate boost type
        val boostType = when (type.lowercase()) {
            "shiny" -> "shiny"
            "breeding" -> "breeding"
            "breedingtime" -> "breedingtime"
            "hatchtime" -> "hatchtime"
            else -> {
                source.sendError(Text.literal("Invalid boost type: $type. Use 'shiny', 'breeding', 'breedingtime', or 'hatchtime'"))
                return 0
            }
        }
        
        // Parse time units
        val durationSeconds = parseTimeUnits(time, timeUnits)
        if (durationSeconds <= 0) {
            source.sendError(Text.literal("Invalid time units: $timeUnits. Use 'seconds'/'s', 'minutes'/'m', or 'hours'/'h'"))
            return 0
        }
        
        // Parse scope
        val scope = if (scopeStr != null) {
            BoostScope.fromString(scopeStr) ?: BoostScope.GLOBAL
        } else {
            BoostScope.GLOBAL
        }
        
        // Validate player if scope is player
        var targetPlayerUuid: UUID? = null
        if (scope == BoostScope.PLAYER) {
            if (playerName == null) {
                source.sendError(Text.literal("Player name required when scope is 'player'"))
                return 0
            }
            val targetPlayer = source.server.playerManager.getPlayer(playerName)
            if (targetPlayer == null) {
                source.sendError(Text.literal("Player not found: $playerName"))
                return 0
            }
            targetPlayerUuid = targetPlayer.uuid
        }
        
        // Note: Boosts of the same type can stack - multiple active boosts will use the best (lowest) multiplier
        // for fastest breeding/hatching. Each boost runs independently and can be extended or stopped separately.
        
        // Create unique event ID
        val eventId = "${boostType}_boost_${System.currentTimeMillis()}"
        
        // Determine event type ID
        val eventTypeId = when (boostType) {
            "shiny" -> "global_shiny_boost"
            "breeding", "breedingtime", "hatchtime" -> "global_breeding_boost"
            else -> return 0
        }
        
        // Create boost name
        val boostName = when (boostType) {
            "shiny" -> "Shiny Boost"
            "breeding" -> "Breeding Boost"
            "breedingtime" -> "Breeding Time Boost"
            "hatchtime" -> "Breeding Hatch Boost"
            else -> "Boost"
        }
        
        // Create event definition parameters
        val parameters = mutableMapOf<String, Any>()
        when (boostType) {
            "shiny" -> {
                parameters["shinyRateMultiplier"] = multiplier
            }
            "breeding" -> {
                // Both breeding and hatch time
                parameters["breedingTimeMultiplier"] = multiplier
                parameters["hatchTimeMultiplier"] = multiplier
            }
            "breedingtime" -> {
                // Only breeding time
                parameters["breedingTimeMultiplier"] = multiplier
            }
            "hatchtime" -> {
                // Only hatch time
                parameters["hatchTimeMultiplier"] = multiplier
            }
        }
        parameters["scope"] = if (scope == BoostScope.GLOBAL) "global" else "player"
        if (targetPlayerUuid != null) {
            parameters["targetPlayer"] = targetPlayerUuid.toString()
        }
        // Enable persistence so boost survives server restarts
        parameters["persistRuntimeData"] = true
        
        // Create event definition
        val eventDefinition = EventDefinition(
            id = eventId,
            type = eventTypeId,
            enabled = true,
            schedule = EventSchedule(manualOnly = true),
            lifecycle = EventLifecycle(
                announceDelaySeconds = 0,
                announceDurationSeconds = 0,
                durationSeconds = durationSeconds,
                cooldownSeconds = 0
            ),
            parameters = parameters
        )
        
        // Register event definition
        registry.registerDefinition(eventDefinition)
        
        // Start the event
        val success = scheduler.startEventManually(eventId)
        if (!success) {
            source.sendError(Text.literal("Failed to start boost event. It may already be running."))
            return 0
        }
        
        // Get the instance ID (it's generated when the event starts)
        val activeInstances = scheduler.getActiveInstances()
        val instance = activeInstances.find { it.eventId == eventId }
        val instanceId = instance?.instanceId ?: eventId
        
        // Create boss bar using instanceId
        if (bossBarManager != null) {
            bossBarManager.createBossBar(
                boostId = instanceId,
                boostName = boostName,
                multiplier = multiplier,
                durationSeconds = durationSeconds,
                scope = scope,
                targetPlayerUuid = targetPlayerUuid
            )
        }
        
        // Send success message
        val scopeText = if (scope == BoostScope.GLOBAL) {
            "all players"
        } else {
            "player $playerName"
        }
        val player = source.player
        val playerContext = PlaceholderContext(player = player)
        val successMsg = placeholderService?.parseText(
            "<green>Boost activated!</green>\n<gray>Type:</gray> <yellow>$boostName</yellow>\n<gray>Multiplier:</gray> <yellow>x$multiplier</yellow>\n<gray>Duration:</gray> <yellow>$time $timeUnits</yellow>\n<gray>Scope:</gray> <yellow>$scopeText</yellow>",
            playerContext
        ) ?: Text.literal("Boost activated: $boostName x$multiplier for $time $timeUnits ($scopeText)")
        
        source.sendFeedback({ successMsg }, true)
        PbgLog.info("booster", "Created boost: $boostName x$multiplier for $durationSeconds seconds ($scopeText)")
        
        return 1
    }
    
    private fun parseTimeUnits(time: Int, units: String): Int {
        return when (units.lowercase()) {
            "seconds", "s", "sec" -> time
            "minutes", "m", "min" -> time * 60
            "hours", "h", "hr" -> time * 3600
            else -> -1
        }
    }
    
    private fun listActiveBoosts(ctx: CommandContext<ServerCommandSource>): Int {
        val source = ctx.source
        val scheduler = EventSchedulerHolder.get()
        val placeholderService = PlaceholderServiceHolder.get()
        val player = source.player
        val playerContext = PlaceholderContext(player = player)
        
        if (scheduler == null) {
            val errorMsg = placeholderService?.parseText(
                "<red>Event system not initialized!</red>",
                playerContext
            ) ?: Text.literal("Event system not initialized!")
            source.sendError(errorMsg)
            return 0
        }
        
        val activeInstances = scheduler.getActiveInstances()
        val boostInstances = activeInstances.filter { 
            it.eventId.contains("boost", ignoreCase = true) || 
            it.definition.type.contains("boost", ignoreCase = true)
        }
        
        if (boostInstances.isEmpty()) {
            val noBoostsMsg = placeholderService?.parseText(
                "<gray>No active boosts.</gray>",
                playerContext
            ) ?: Text.literal("No active boosts.")
            source.sendFeedback({ noBoostsMsg }, false)
            return 1
        }
        
        val header = placeholderService?.parseText(
            "<green><bold>Active Boosts:</bold></green>",
            playerContext
        ) ?: Text.literal("Active Boosts:")
        source.sendFeedback({ header }, false)
        
        for (instance in boostInstances) {
            val boostType = instance.definition.type
            val multiplier = when {
                boostType.contains("shiny", ignoreCase = true) -> {
                    instance.definition.parameters["shinyRateMultiplier"] as? Number ?: 1.0
                }
                boostType.contains("breeding", ignoreCase = true) -> {
                    instance.definition.parameters["breedingTimeMultiplier"] as? Number ?: 1.0
                }
                else -> 1.0
            }
            
            val boostName = when {
                boostType.contains("shiny", ignoreCase = true) -> "Shiny Boost"
                boostType.contains("breeding", ignoreCase = true) -> "Breeding Boost"
                else -> "Boost"
            }
            
            val scope = instance.definition.parameters["scope"] as? String ?: "global"
            val scopeText = if (scope == "global") "all players" else "specific player"
            
            val startTick = instance.startTick ?: instance.createdTick
            val elapsedTicks = source.server.overworld.time - startTick
            val totalTicks = instance.definition.lifecycle.durationSeconds * 20L
            val remainingTicks = (totalTicks - elapsedTicks).coerceAtLeast(0)
            val remainingSeconds = (remainingTicks / 20).coerceAtLeast(0)
            val minutes = remainingSeconds / 60
            val seconds = remainingSeconds % 60
            val timeString = if (minutes > 0) {
                String.format("%d:%02d", minutes, seconds)
            } else {
                "${remainingSeconds}s"
            }
            
            val boostMsg = placeholderService?.parseText(
                "<yellow>• $boostName</yellow> <gray>x$multiplier</gray> <gray>($timeString remaining, $scopeText)</gray>",
                playerContext
            ) ?: Text.literal("• $boostName x$multiplier ($timeString remaining, $scopeText)")
            source.sendFeedback({ boostMsg }, false)
        }
        
        return 1
    }
    
    private fun showBoostStatus(ctx: CommandContext<ServerCommandSource>): Int {
        val source = ctx.source
        val scheduler = EventSchedulerHolder.get()
        val placeholderService = PlaceholderServiceHolder.get()
        val player = source.player
        val playerContext = PlaceholderContext(player = player)
        
        if (scheduler == null) {
            val errorMsg = placeholderService?.parseText(
                "<red>Event system not initialized!</red>",
                playerContext
            ) ?: Text.literal("Event system not initialized!")
            source.sendError(errorMsg)
            return 0
        }
        
        // Get active boost instances
        val activeInstances = scheduler.getActiveInstances()
        val boostInstances = activeInstances.filter { 
            it.eventId.contains("boost", ignoreCase = true) || 
            it.definition.type.contains("boost", ignoreCase = true)
        }
        
        if (boostInstances.isEmpty()) {
            val noBoostsMsg = placeholderService?.parseText(
                "<gray>No active boosts.</gray>",
                playerContext
            ) ?: Text.literal("No active boosts.")
            source.sendFeedback({ noBoostsMsg }, false)
        } else {
            val header = placeholderService?.parseText(
                "<green><bold>Active Boost Status:</bold></green>",
                playerContext
            ) ?: Text.literal("Active Boost Status:")
            source.sendFeedback({ header }, false)
            
            for (instance in boostInstances) {
                try {
                    val definition = instance.definition
                    val params = definition.parameters
                    val defType = definition.type
                    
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
                    val scopeText = if (scopeStr == "global") "Global" else "Player"
                    
                    val startTick = instance.startTick ?: instance.createdTick
                    val currentTick = source.server.overworld.time
                    val elapsedTicks = currentTick - startTick
                    val totalTicks = definition.lifecycle.durationSeconds * 20L
                    val remainingTicks = (totalTicks - elapsedTicks).coerceAtLeast(0)
                    val remainingSeconds = (remainingTicks / 20).coerceAtLeast(0)
                    val minutes = remainingSeconds / 60
                    val seconds = remainingSeconds % 60
                    val timeString = if (minutes > 0) {
                        String.format("%d:%02d", minutes, seconds)
                    } else {
                        "${remainingSeconds}s"
                    }
                    
                    val boostMsg = placeholderService?.parseText(
                        "<yellow>• $boostName</yellow> <gray>x$multiplier</gray> <gray>($timeString remaining, $scopeText)</gray>",
                        playerContext
                    ) ?: Text.literal("• $boostName x$multiplier ($timeString remaining, $scopeText)")
                    source.sendFeedback({ boostMsg }, false)
                } catch (e: Exception) {
                    PbgLog.warn("booster", "Error displaying boost status: ${e.message}")
                }
            }
        }
        
        // Also check breeding hook status if available
        try {
            val breedingHookClass = Class.forName("dev.pbg.eventcobblemon.hooks.BreedingRateHookHolder")
            val getMethod = breedingHookClass.getMethod("get")
            val hook = getMethod.invoke(null)
            
            if (hook != null) {
                val breedingMultiplierMethod = hook.javaClass.getMethod("getActiveBreedingMultiplier")
                val hatchMultiplierMethod = hook.javaClass.getMethod("getActiveHatchMultiplier")
                val breedingMultiplier = breedingMultiplierMethod.invoke(hook) as? Double ?: 1.0
                val hatchMultiplier = hatchMultiplierMethod.invoke(hook) as? Double ?: 1.0
                
                if (breedingMultiplier != 1.0 || hatchMultiplier != 1.0) {
                    val hookHeader = placeholderService?.parseText(
                        "<green><bold>Breeding Hook Status:</bold></green>",
                        playerContext
                    ) ?: Text.literal("Breeding Hook Status:")
                    source.sendFeedback({ hookHeader }, false)
                    
                    if (breedingMultiplier != 1.0) {
                        val breedingMsg = placeholderService?.parseText(
                            "<gray>Breeding Time Multiplier:</gray> <yellow>x$breedingMultiplier</yellow> <gray>(${if (breedingMultiplier > 1.0) breedingMultiplier.toInt() else (1.0 / breedingMultiplier.coerceAtLeast(0.001)).toInt()}x faster)</gray>",
                            playerContext
                        ) ?: Text.literal("Breeding Time Multiplier: x$breedingMultiplier (${(1.0 / breedingMultiplier).toInt()}x faster)")
                        source.sendFeedback({ breedingMsg }, false)
                    }
                    
                    if (hatchMultiplier != 1.0) {
                        val hatchMsg = placeholderService?.parseText(
                            "<gray>Hatch Time Multiplier:</gray> <yellow>x$hatchMultiplier</yellow> <gray>(${if (hatchMultiplier > 1.0) hatchMultiplier.toInt() else (1.0 / hatchMultiplier.coerceAtLeast(0.001)).toInt()}x faster)</gray>",
                            playerContext
                        ) ?: Text.literal("Hatch Time Multiplier: x$hatchMultiplier (${(1.0 / hatchMultiplier).toInt()}x faster)")
                        source.sendFeedback({ hatchMsg }, false)
                    }
                }
            }
        } catch (e: Exception) {
            // Breeding hook not available, that's okay
            PbgLog.debug("booster", "Breeding hook not available: ${e.message}")
        }
        
        return 1
    }
    
    private fun stopBoost(ctx: CommandContext<ServerCommandSource>, boostId: String): Int {
        val source = ctx.source
        val scheduler = EventSchedulerHolder.get()
        val placeholderService = PlaceholderServiceHolder.get()
        val bossBarManager = BoostBossBarManagerHolder.get()
        val player = source.player
        val playerContext = PlaceholderContext(player = player)
        
        if (scheduler == null) {
            val errorMsg = placeholderService?.parseText(
                "<red>Event system not initialized!</red>",
                playerContext
            ) ?: Text.literal("Event system not initialized!")
            source.sendError(errorMsg)
            return 0
        }
        
        // Find the boost instance by instanceId or eventId
        val activeInstances = scheduler.getActiveInstances()
        val boostInstance = activeInstances.find { 
            it.instanceId == boostId || it.eventId == boostId ||
            (it.eventId.contains("boost", ignoreCase = true) && boostId in it.instanceId) ||
            (it.eventId.contains("boost", ignoreCase = true) && boostId in it.eventId)
        }
        
        if (boostInstance == null) {
            val errorMsg = placeholderService?.parseText(
                "<red>Boost not found: $boostId</red>",
                playerContext
            ) ?: Text.literal("Boost not found: $boostId")
            source.sendError(errorMsg)
            return 0
        }
        
        // End the event
        val ended = scheduler.endEvent(boostInstance.instanceId, EndReason.CANCELLED)
        if (!ended) {
            val errorMsg = placeholderService?.parseText(
                "<red>Failed to stop boost: $boostId</red>",
                playerContext
            ) ?: Text.literal("Failed to stop boost: $boostId")
            source.sendError(errorMsg)
            return 0
        }
        
        // Remove boss bar
        bossBarManager?.removeBossBar(boostInstance.instanceId)
        bossBarManager?.removeBossBar(boostInstance.eventId)
        
        val successMsg = placeholderService?.parseText(
            "<green>Boost stopped: $boostId</green>",
            playerContext
        ) ?: Text.literal("Boost stopped: $boostId")
        source.sendFeedback({ successMsg }, true)
        PbgLog.info("booster", "Stopped boost: $boostId")
        
        return 1
    }
    
    private fun stopAllBoosts(ctx: CommandContext<ServerCommandSource>): Int {
        val source = ctx.source
        val scheduler = EventSchedulerHolder.get()
        val placeholderService = PlaceholderServiceHolder.get()
        val bossBarManager = BoostBossBarManagerHolder.get()
        val player = source.player
        val playerContext = PlaceholderContext(player = player)
        
        if (scheduler == null) {
            val errorMsg = placeholderService?.parseText(
                "<red>Event system not initialized!</red>",
                playerContext
            ) ?: Text.literal("Event system not initialized!")
            source.sendError(errorMsg)
            return 0
        }
        
        val activeInstances = scheduler.getActiveInstances()
        val boostInstances = activeInstances.filter { 
            it.eventId.contains("boost", ignoreCase = true) || 
            it.definition.type.contains("boost", ignoreCase = true)
        }
        
        if (boostInstances.isEmpty()) {
            val noBoostsMsg = placeholderService?.parseText(
                "<gray>No active boosts to stop.</gray>",
                playerContext
            ) ?: Text.literal("No active boosts to stop.")
            source.sendFeedback({ noBoostsMsg }, false)
            return 1
        }
        
        var stoppedCount = 0
        for (instance in boostInstances) {
            val ended = scheduler.endEvent(instance.instanceId, EndReason.CANCELLED)
            if (ended) {
                bossBarManager?.removeBossBar(instance.instanceId)
                bossBarManager?.removeBossBar(instance.eventId)
                stoppedCount++
            }
        }
        
        val successMsg = placeholderService?.parseText(
            "<green>Stopped $stoppedCount boost(s)</green>",
            playerContext
        ) ?: Text.literal("Stopped $stoppedCount boost(s)")
        source.sendFeedback({ successMsg }, true)
        PbgLog.info("booster", "Stopped $stoppedCount boost(s)")
        
        return 1
    }
    
    private fun extendBoost(
        ctx: CommandContext<ServerCommandSource>,
        boostId: String,
        time: Int,
        timeUnits: String
    ): Int {
        val source = ctx.source
        val scheduler = EventSchedulerHolder.get()
        val placeholderService = PlaceholderServiceHolder.get()
        val bossBarManager = BoostBossBarManagerHolder.get()
        val player = source.player
        val playerContext = PlaceholderContext(player = player)
        
        if (scheduler == null) {
            val errorMsg = placeholderService?.parseText(
                "<red>Event system not initialized!</red>",
                playerContext
            ) ?: Text.literal("Event system not initialized!")
            source.sendError(errorMsg)
            return 0
        }
        
        // Parse time units
        val extensionSeconds = parseTimeUnits(time, timeUnits)
        if (extensionSeconds <= 0) {
            source.sendError(Text.literal("Invalid time units: $timeUnits. Use 'seconds'/'s', 'minutes'/'m', or 'hours'/'h'"))
            return 0
        }
        
        // Find the boost instance
        val activeInstances = scheduler.getActiveInstances()
        val boostInstance = activeInstances.find { 
            it.instanceId == boostId || it.eventId == boostId ||
            (it.eventId.contains("boost", ignoreCase = true) && boostId in it.instanceId) ||
            (it.eventId.contains("boost", ignoreCase = true) && boostId in it.eventId)
        }
        
        if (boostInstance == null) {
            val errorMsg = placeholderService?.parseText(
                "<red>Boost not found: $boostId</red>",
                playerContext
            ) ?: Text.literal("Boost not found: $boostId")
            source.sendError(errorMsg)
            return 0
        }
        
        // Check if boost is running
        if (boostInstance.state != dev.pbg.eventengine.model.EventState.RUNNING) {
            val errorMsg = placeholderService?.parseText(
                "<red>Boost is not running. Only running boosts can be extended.</red>",
                playerContext
            ) ?: Text.literal("Boost is not running. Only running boosts can be extended.")
            source.sendError(errorMsg)
            return 0
        }
        
        // Get current extension (if any) and add to it
        val currentExtension = (boostInstance.runtimeData["durationExtensionSeconds"] as? Number)?.toLong() ?: 0L
        val newExtension = currentExtension + extensionSeconds
        
        // Store extension in runtimeData
        scheduler.updateInstance(boostInstance.instanceId) { instance ->
            instance.copy(
                runtimeData = instance.runtimeData.toMutableMap().apply {
                    put("durationExtensionSeconds", newExtension)
                }
            )
        }
        
        // Update boss bar with extended duration
        bossBarManager?.extendBossBar(boostInstance.instanceId, extensionSeconds)
        
        // Calculate total duration for display
        val originalDuration = boostInstance.definition.lifecycle.durationSeconds
        val totalDuration = originalDuration + newExtension.toInt()
        
        val timeText = formatDuration(extensionSeconds)
        val successMsg = placeholderService?.parseText(
            "<green>Extended boost by $timeText. New total duration: ${formatDuration(totalDuration)}</green>",
            playerContext
        ) ?: Text.literal("Extended boost by $timeText. New total duration: ${formatDuration(totalDuration)}")
        source.sendFeedback({ successMsg }, true)
        PbgLog.info("booster", "Extended boost $boostId by $extensionSeconds seconds (total extension: $newExtension seconds)")
        
        return 1
    }
    
    private fun formatDuration(seconds: Int): String {
        return when {
            seconds >= 3600 -> "${seconds / 3600} h ${(seconds % 3600) / 60} m"
            seconds >= 60 -> "${seconds / 60} m ${seconds % 60} s"
            else -> "$seconds s"
        }
    }
}

