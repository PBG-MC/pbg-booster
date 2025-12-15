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
- Color-coded by boost type (yellow for shiny, blue for breeding, purple for others)
- Automatic player management (adds new players to global boosts)
- Progress bar showing time remaining

### Command Interface
- `/booster` command for boost management
- Create boosts with custom duration and scope
- List active boosts
- Remove boosts manually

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
/booster create <name> <multiplier> <duration> [player]
/booster list
/booster remove <id>
```

### Boss Bar Features

- **Automatic Updates**: Boss bars update every server tick to show remaining time
- **Player Management**: Global boosts automatically add new players who join
- **Color Coding**: 
  - Yellow for "shiny" boosts
  - Blue for "breeding" boosts
  - Purple for other boosts
- **Progress Display**: Shows time remaining in MM:SS or seconds format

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
- Fixed boss bar imports for Minecraft 1.21.1 (moved from `net.minecraft.world` to `net.minecraft.entity.boss`)
- Fixed BossBar color enum (replaced AQUA with BLUE)
- Added automatic player management for global boosts
- Implemented real-time countdown display

## License

Part of the PBG Platform. See main repository for license details.

