package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.flags.FlagDef_AllowPvP;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PvPWorldSettingsTest {
    final WorldSettingsManager settings = new WorldSettingsManager();
    final WorldSettings arena = settings.create("arena");
    final WorldSettings lobby = settings.create("lobby");
    final World arenaWorld = mock(World.class);
    final World lobbyWorld = mock(World.class);
    final Location inside = new Location(arenaWorld, 1, 64, 1);
    final Location outside = new Location(lobbyWorld, 1, 64, 1);
    final Player player = mock(Player.class);
    // The full constructor registers enchantments and potion types through the server registry.
    final FlagDef_AllowPvP pvp = mock(FlagDef_AllowPvP.class, CALLS_REAL_METHODS);
    final Flag enabled = new Flag(pvp, "");
    MockedStatic<MessagingUtil> messages;

    @BeforeEach void setup() {
        when(arenaWorld.getName()).thenReturn("arena");
        when(lobbyWorld.getName()).thenReturn("lobby");
        when(player.getWorld()).thenReturn(lobbyWorld);
        arena.pvpRequiresClaimFlag = lobby.pvpRequiresClaimFlag = true;
        arena.pvpEnterClaimMessage = "Arena ahead";
        arena.pvpExitClaimMessage = "Arena behind";
        lobby.pvpEnterClaimMessage = "Lobby ahead";
        lobby.pvpExitClaimMessage = "Lobby behind";
        pvp.updateSettings(settings);
        messages = mockStatic(MessagingUtil.class);
    }

    @AfterEach void close() {
        messages.close();
    }

    @Test void entryUsesTheDestinationWorld() {
        arena.pvpEnterClaimMessageEnabled = true;
        pvp.onChangeClaim(player, outside, inside, null, null, null, enabled);
        messages.verify(() -> MessagingUtil.sendMessage(player, TextMode.Warn + "Arena ahead"));
    }

    @Test void exitHasAnIndependentSwitchAndUsesTheDepartedWorld() {
        arena.pvpExitClaimMessageEnabled = true;
        pvp.onChangeClaim(player, inside, outside, null, null, enabled, null);
        messages.verify(() -> MessagingUtil.sendMessage(player, TextMode.Success + "Arena behind"));
    }

    @Test void entryOnlyDoesNotAnnounceExit() {
        lobby.pvpEnterClaimMessageEnabled = true;
        pvp.onChangeClaim(player, outside, outside, null, null, enabled, null);
        messages.verifyNoInteractions();
    }

    @Test void neverAnnounceSafetyWhenTheDestinationAllowsUnrestrictedPvP() {
        when(player.getWorld()).thenReturn(arenaWorld);
        arena.pvpEnterClaimMessageEnabled = arena.pvpExitClaimMessageEnabled = true;
        lobby.pvpRequiresClaimFlag = false;
        pvp.onChangeClaim(player, inside, outside, null, null, enabled, null);
        messages.verifyNoInteractions();
    }

    @Test void noMessagesBetweenTwoEnabledClaimsOrInAnUnrestrictedWorld() {
        lobby.pvpEnterClaimMessageEnabled = lobby.pvpExitClaimMessageEnabled = true;
        pvp.onChangeClaim(player, inside, outside, null, null, enabled, enabled);
        lobby.pvpRequiresClaimFlag = false;
        pvp.onChangeClaim(player, null, outside, null, null, null, enabled);
        messages.verifyNoInteractions();
    }

    @Test void worldsLoadedLaterUseSavedRulesWithoutRewritingTheirConfiguration() {
        var config = new YamlConfiguration();
        String prefix = "World Flags.seasons.winter.";
        config.set(prefix + "PvP Only In PvP-Flagged Claims", true);
        config.set(prefix + "Send Message On Exit PvP Enabled Claim", true);
        config.set(prefix + "ExitMessage", "Leaving winter");
        config.set(prefix + "Default Gamemode", "adventure");
        config.set(prefix + "Reset Flags On Transfer Claim", true);
        var before = config.getConfigurationSection("World Flags.seasons.winter").getValues(false);
        var next = new WorldSettingsManager();
        GPFlagsConfig.applyWorldSettings(config, next, List.of("lobby"));
        WorldSettings late = next.get("seasons.winter");
        assertAll(() -> assertTrue(late.pvpRequiresClaimFlag),
                () -> assertTrue(late.pvpExitClaimMessageEnabled),
                () -> assertEquals("Leaving winter", late.pvpExitClaimMessage),
                () -> assertTrue(late.clearFlagsOnTransferClaim),
                () -> assertEquals("adventure", late.worldGamemodeDefault),
                () -> assertEquals(before, config.getConfigurationSection("World Flags.seasons.winter").getValues(false)));
    }

    @Test void newlyCreatedWorldUsesTheSameDefaultsAsAWorldLoadedAtStartup() {
        var config = new YamlConfiguration();
        var next = new WorldSettingsManager();
        GPFlagsConfig.applyWorldSettings(config, next, List.of("lobby"));
        var loaded = next.get("lobby");
        var late = next.get("new");
        assertAll(() -> assertEquals(loaded.noMobSpawnIgnoreSpawners, late.noMobSpawnIgnoreSpawners),
                () -> assertEquals(loaded.noMonsterSpawnIgnoreSpawners, late.noMonsterSpawnIgnoreSpawners),
                () -> assertEquals(loaded.worldGamemodeDefault, late.worldGamemodeDefault));
    }

    @Test void invalidModesFallBackInMemoryAndOnlyLoadedWorldsAreRepairedOnDisk() {
        var config = new YamlConfiguration();
        config.set("World Flags.lobby.Default Gamemode", "missing");
        config.set("World Flags.dormant.Default Gamemode", "unknown");
        var next = new WorldSettingsManager();
        GPFlagsConfig.applyWorldSettings(config, next, List.of("lobby"));
        assertEquals("survival", next.get("lobby").worldGamemodeDefault);
        assertEquals("survival", next.get("dormant").worldGamemodeDefault);
        assertEquals("survival", config.getString("World Flags.lobby.Default Gamemode"));
        assertEquals("unknown", config.getString("World Flags.dormant.Default Gamemode"));
    }

    @Test void configuredMessagesAndSpawnSettingsSurviveAWorldReload() throws Exception {
        var config = new YamlConfiguration();
        String prefix = "World Flags.arena.";
        config.set(prefix + "PvP Only In PvP-Flagged Claims", true);
        config.set(prefix + "Send Message On Enter PvP Enabled Claim", true);
        config.set(prefix + "Message", "Arena ahead");
        config.set(prefix + "Message To Send When PvP Is Denied", "Wrong area");
        config.set(prefix + "NoMonsterSpawn Flag Ignores Spawners and Eggs", false);
        config.set(prefix + "NoMobSpawn Flag Ignores Spawners and Eggs", false);
        GPFlagsConfig.applyWorldSettings(config, new WorldSettingsManager(), List.of("arena"));
        config.loadFromString(config.saveToString());
        var next = new WorldSettingsManager();
        GPFlagsConfig.applyWorldSettings(config, next, List.of("lobby"));
        var saved = next.get("arena");
        assertTrue(saved.pvpRequiresClaimFlag);
        assertTrue(saved.pvpEnterClaimMessageEnabled);
        assertEquals("Arena ahead", saved.pvpEnterClaimMessage);
        assertEquals("Wrong area", saved.pvpDeniedMessage);
        assertFalse(saved.noMonsterSpawnIgnoreSpawners);
        assertFalse(saved.noMobSpawnIgnoreSpawners);
    }
}
