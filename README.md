# PBG Booster

Boost management system with visual boss bar support for the PBG Platform. Provides a framework for creating temporary boosts (shiny rates, breeding rates, etc.) with server-wide or player-specific scopes.

## Features

### Boost Management
- **BoostScope** - Global or player-specific boost targeting
- **BoostBossBarManager** - Visual boss bar display for active boosts
- Automatic boost expiration and cleanup
- Real-time progress tracking with countdown timers

### Boss Bar Integration
- Visual boss bars showing boost name, multiplier, and remaining time
- Time format: `1h:21m:10s` (hours:minutes:seconds) for better readability
- Color-coded by boost type (yellow for shiny, blue for breeding, purple for others)
- Automatic player management (adds new players to global boosts, removes on disconnect)
- Progress bar showing time remaining
- Boss bars persist across server restarts and are restored automatically
- Synchronized with event engine lifecycle

### Command Interface
- `/booster start <type> <multiplier> <time> <timeUnits> [scope] [player]` - Create a new boost
  - Types: `shiny`, `breeding`, `breedingtime`, `hatchtime`
  - Multiplier: 0.1 to 10.0 (values > 1.0 are automatically inverted for faster breeding/hatching)
  - Time units: `seconds`/`s`, `minutes`/`m`, `hours`/`h`
  - Scope: `global` (default) or `player`
- `/booster stop [boostId]` - Stop a specific boost or all boosts
- `/booster extend <boostId> <time> <timeUnits>` - Extend a running boost's duration
- `/booster list` - List all active boosts
- `/booster status` - Show detailed status of active boosts

## Module Structure

```
pbg-booster/
├── BoostBossBarData.kt       # Data class for boost boss bar state
├── BoostBossBarManager.kt    # Boss bar lifecycle management
├── BoosterCommand.kt        # Command registration
├── BoostScope.kt            # Enum for boost targeting (GLOBAL, PLAYER)
└── PbgBooster.kt            # Main initializer
```

## Usage

### Creating Boosts

Boosts can be created programmatically or via commands:

```kotlin
// Get the boss bar manager
val manager = BoostBossBarManagerHolder.get()

// Create a global shiny boost
manager?.createBossBar(
    boostId = "shiny_boost_001",
    boostName = "Shiny Boost",
    multiplier = 2.0,
    durationSeconds = 3600, // 1 hour
    scope = BoostScope.GLOBAL
)

// Create a player-specific breeding boost
manager?.createBossBar(
    boostId = "breeding_boost_001",
    boostName = "Breeding Boost",
    multiplier = 1.5,
    durationSeconds = 1800, // 30 minutes
    scope = BoostScope.PLAYER,
    targetPlayerUuid = player.uuid
)
```

### Command Usage

```
# Create a global shiny boost (2x faster, 1 hour)
/booster start shiny 2.0 1 h

# Create a breeding time boost (only affects breeding, not hatching)
/booster start breedingtime 2.0 30 m

# Create a hatch time boost (only affects hatching, not breeding)
/booster start hatchtime 2.0 1 h

# Create a full breeding boost (affects both breeding and hatching)
/booster start breeding 2.0 1 h

# Create a player-specific boost
/booster start shiny 2.0 1 h player <playerName>

# Extend a running boost by 30 minutes
/booster extend <boostId> 30 m

# Stop a specific boost
/booster stop <boostId>

# Stop all active boosts
/booster stop

# List all active boosts
/booster list

# Show detailed status
/booster status
```

### Boss Bar Features

- **Automatic Updates**: Boss bars update every server tick to show remaining time
- **Player Management**: Global boosts automatically add new players who join, removes on disconnect
- **Persistence**: Boss bars are saved and restored across server restarts
- **Color Coding**: 
  - Yellow for "shiny" boosts
  - Blue for "breeding" boosts
  - Purple for other boosts
- **Time Format**: Displays remaining time as `1h:21m:10s` (hours:minutes:seconds) for clarity
- **Progress Display**: Visual progress bar showing time remaining
- **Synchronization**: Automatically syncs with event engine - boss bars removed when events end

## Dependencies

- **pbg-core** - Shared infrastructure and logging
- **Minecraft:** 1.21.1
- **Fabric API:** 0.116.7+1.21.1
- **Fabric Language Kotlin:** 1.13.0+kotlin.2.1.0

## Technical Details

### Boss Bar Implementation

Uses Minecraft's `ServerBossBar` class from `net.minecraft.entity.boss` package:
- `BossBar.Color` enum for color selection
- `BossBar.Style.PROGRESS` for progress bar display
- Automatic player tracking and cleanup

### Lifecycle Management

- Boss bars are created when boosts start
- Updated every server tick via `ServerTickEvents.END_SERVER_TICK`
- Automatically removed when boosts expire
- Cleaned up on server shutdown

## API Access

```kotlin
// Get boss bar manager
val manager = BoostBossBarManagerHolder.get()

// Check if boost has active boss bar
val hasBar = manager?.hasBossBar("boost_id") ?: false

// Manually remove a boss bar
manager?.removeBossBar("boost_id")

// Remove all boss bars (cleanup)
manager?.removeAll()
```

## Recent Changes

### v0.1.0-SNAPSHOT
- **Boost Persistence**: Boosts now persist across server restarts and are automatically restored
- **Boss Bar Persistence**: Boss bars are restored on server start for active boosts
- **Player Join/Leave Handling**: Boss bars automatically shown to new players and hidden on disconnect
- **Separate Boost Types**: Added `breedingtime` and `hatchtime` boost types for independent control
  - `breedingtime` - Only affects breeding time
  - `hatchtime` - Only affects hatching time (displays as "Breeding Hatch Boost")
  - `breeding` - Affects both (original behavior)
- **Boost Stacking**: Multiple boosts of the same type can run simultaneously (uses best multiplier)
- **Extend Command**: Added `/booster extend <boostId> <time> <timeUnits>` to extend running boosts
- **Improved Time Format**: Boss bar now shows time as `1h:21m:10s` instead of `MM:SS`
- **Status Command**: Fixed `/booster status` to show accurate boost information
- **Multiplier Logic**: Fixed multiplier inversion (2.0 = 2x faster, not 2x slower)
- **Event Integration**: Full integration with pbg-event-engine for lifecycle management
- Fixed boss bar imports for Minecraft 1.21.1 (moved from `net.minecraft.world` to `net.minecraft.entity.boss`)
- Fixed BossBar color enum (replaced AQUA with BLUE)
- Added automatic player management for global boosts
- Implemented real-time countdown display

## License

Part of the PBG Platform. See main repository for license details.

