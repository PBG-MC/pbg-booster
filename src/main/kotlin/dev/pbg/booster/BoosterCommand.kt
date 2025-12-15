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
 * Command for creating boost events with boss bars.
 * Syntax: /booster <type> <multiplier> <time> <timeUnits> [scope] [player]
 */
object BoosterCommand {
    
    fun register(dispatcher: CommandDispatcher<ServerCommandSource>) {
        dispatcher.register(
            literal("booster")
                .requires { source ->
                    PermissionServiceHolder.get().hasPermission(source, "pbg.booster.use")
                }
                .then(argument("type", StringArgumentType.string())
                    .suggests { _, builder ->
                        builder.suggest("shiny")
                        builder.suggest("breeding")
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
            else -> {
                source.sendError(Text.literal("Invalid boost type: $type. Use 'shiny' or 'breeding'"))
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
        
        // Create unique event ID
        val eventId = "${boostType}_boost_${System.currentTimeMillis()}"
        
        // Determine event type ID
        val eventTypeId = when (boostType) {
            "shiny" -> "global_shiny_boost"
            "breeding" -> "global_breeding_boost"
            else -> return 0
        }
        
        // Create boost name
        val boostName = when (boostType) {
            "shiny" -> "Shiny Boost"
            "breeding" -> "Breeding Boost"
            else -> "Boost"
        }
        
        // Create event definition parameters
        val parameters = mutableMapOf<String, Any>()
        when (boostType) {
            "shiny" -> {
                parameters["shinyRateMultiplier"] = multiplier
            }
            "breeding" -> {
                parameters["breedingTimeMultiplier"] = multiplier
                parameters["hatchTimeMultiplier"] = multiplier
            }
        }
        parameters["scope"] = if (scope == BoostScope.GLOBAL) "global" else "player"
        if (targetPlayerUuid != null) {
            parameters["targetPlayer"] = targetPlayerUuid.toString()
        }
        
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
        val successMsg = placeholderService?.parseText(
            "<green>Boost activated!</green>\n<gray>Type:</gray> <yellow>$boostName</yellow>\n<gray>Multiplier:</gray> <yellow>x$multiplier</yellow>\n<gray>Duration:</gray> <yellow>$time $timeUnits</yellow>\n<gray>Scope:</gray> <yellow>$scopeText</yellow>",
            PlaceholderContext()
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
}

