package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.FlagManager.ClaimEdit;
import me.ryanhamshire.GPFlags.event.PlayerPostClaimBorderEvent;
import me.ryanhamshire.GPFlags.event.PlayerPreClaimBorderEvent;
import me.ryanhamshire.GPFlags.flags.FlagDef_PlayerGamemode;
import me.ryanhamshire.GPFlags.flags.FlagDef_PlayerTime;
import me.ryanhamshire.GPFlags.flags.FlagDef_PlayerWeather;
import me.ryanhamshire.GPFlags.flags.FlagDefinition;
import me.ryanhamshire.GPFlags.listener.PlayerListener;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.events.ClaimTransferEvent;
import me.ryanhamshire.GriefPrevention.events.TrustChangedEvent;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerEnvironmentTest {
    @TempDir Path folder;
    final GPFlags plugin = mock(GPFlags.class);
    final World home = mock(World.class), other = mock(World.class);
    final Location first = new Location(home, 5, 64, 7);
    final Location second = new Location(home, 20, 64, 7);
    final Location outside = new Location(other, 5, 64, 7);
    final Claim one = mock(Claim.class), two = mock(Claim.class);
    final DataStore claims = mock(DataStore.class);
    final Player player = mock(Player.class);
    final UUID id = UUID.randomUUID();
    final PluginManager events = mock(PluginManager.class);
    final List<Runnable> later = new ArrayList<>();
    Location current = outside;
    long offset;
    boolean relative = true;
    WeatherType weather;
    GriefPrevention previous;
    MockedStatic<Bukkit> bukkit;
    MockedStatic<GPFlags> gp;
    MockedStatic<MessagingUtil> messages;
    FlagManager flags;
    FlagDef_PlayerTime clock;
    FlagDef_PlayerWeather sky;
    FlagDef_PlayerGamemode modes;
    GameMode mode = GameMode.SURVIVAL;
    final WorldSettingsManager settings = new WorldSettingsManager();

    @BeforeEach void setup() {
        previous = GriefPrevention.instance;
        GriefPrevention.instance = mock(GriefPrevention.class);
        GriefPrevention.instance.dataStore = claims;
        when(GriefPrevention.instance.claimsEnabledForWorld(any())).thenReturn(true);
        when(claims.getClaimAt(eq(first), eq(false), any())).thenReturn(one);
        when(claims.getClaimAt(eq(second), eq(false), any())).thenReturn(two);
        when(claims.getClaim(1L)).thenReturn(one);
        when(claims.getClaim(2L)).thenReturn(two);
        when(claims.getPlayerData(id)).thenReturn(mock(me.ryanhamshire.GriefPrevention.PlayerData.class));
        when(one.getID()).thenReturn(1L);
        when(two.getID()).thenReturn(2L);
        when(home.getName()).thenReturn("home");
        when(other.getName()).thenReturn("other");
        when(home.getMaxHeight()).thenReturn(320);
        when(other.getMaxHeight()).thenReturn(320);
        settings.create("home").worldGamemodeDefault = "survival";
        settings.create("other").worldGamemodeDefault = "adventure";
        when(plugin.getWorldSettingsManager()).thenReturn(settings);
        when(plugin.getPlayerListener()).thenReturn(new PlayerListener());
        when(player.getGameMode()).thenAnswer(call -> mode);
        when(player.getWorld()).thenAnswer(call -> current.getWorld());
        when(player.isOnGround()).thenReturn(true);
        doAnswer(call -> { mode = call.getArgument(0); return null; }).when(player).setGameMode(any());
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.getLocation()).thenAnswer(call -> current);
        when(player.getPlayerTimeOffset()).thenAnswer(call -> offset);
        when(player.isPlayerTimeRelative()).thenAnswer(call -> relative);
        when(player.getPlayerWeather()).thenAnswer(call -> weather);
        doAnswer(call -> {
            offset = call.getArgument(0);
            relative = call.getArgument(1);
            return null;
        }).when(player).setPlayerTime(anyLong(), anyBoolean());
        doAnswer(call -> { offset = 0; relative = true; return null; }).when(player).resetPlayerTime();
        doAnswer(call -> { weather = call.getArgument(0); return null; }).when(player).setPlayerWeather(any());
        doAnswer(call -> { weather = null; return null; }).when(player).resetPlayerWeather();

        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getServer).thenReturn(mock(Server.class, RETURNS_DEEP_STUBS));
        bukkit.when(Bukkit::getPluginManager).thenReturn(events);
        bukkit.when(Bukkit::getLogger).thenReturn(mock(java.util.logging.Logger.class));
        bukkit.when(Bukkit::getWorlds).thenReturn(List.of(home, other));
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
        bukkit.when(Bukkit::getOnlinePlayers).thenAnswer(call -> List.of(player));
        var scheduler = mock(BukkitScheduler.class);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), eq(1L))).thenAnswer(call -> {
            later.add(call.getArgument(1));
            return null;
        });
        gp = mockStatic(GPFlags.class);
        gp.when(GPFlags::getInstance).thenReturn(plugin);
        messages = mockStatic(MessagingUtil.class);
        flags = new FlagManager();
        when(plugin.getFlagManager()).thenReturn(flags);
        clock = new FlagDef_PlayerTime(flags, plugin);
        sky = new FlagDef_PlayerWeather(flags, plugin);
        modes = new FlagDef_PlayerGamemode(flags, plugin);
        flags.registerFlagDefinition(clock);
        flags.registerFlagDefinition(sky);
        flags.registerFlagDefinition(modes);
        doAnswer(call -> {
            PlayerPostClaimBorderEvent event = call.getArgument(0);
            clock.onPostMove(event);
            sky.onPostMove(event);
            modes.onPostMove(event);
            return null;
        }).when(events).callEvent(any(PlayerPostClaimBorderEvent.class));
        edit(one, clock, ClaimEdit.SET, "day");
        edit(one, sky, ClaimEdit.SET, "rain");
        tick();
    }

    @AfterEach void reset() {
        GriefPrevention.instance = previous;
        if (messages != null) messages.close();
        if (gp != null) gp.close();
        if (bukkit != null) bukkit.close();
    }

    void edit(Claim claim, FlagDefinition definition, ClaimEdit edit, String... args) {
        assertTrue(flags.editClaimFlag(folder.resolve("flags.yml").toFile(),
                claim, definition, edit, player, args).isSuccess());
    }

    void tick() {
        var tasks = List.copyOf(later);
        later.clear();
        tasks.forEach(Runnable::run);
    }

    void move(Location proposed, Location actual) {
        assertFalse(PlayerListener.flagsPreventMovement(proposed, current, player));
        current = actual;
        tick();
    }

    void expect(long expectedTime, boolean expectedRelative, WeatherType expectedWeather) {
        assertAll(() -> assertEquals(expectedTime, offset),
                () -> assertEquals(expectedRelative, relative),
                () -> assertEquals(expectedWeather, weather));
    }

    @Test void laterCancellationNeverAppliesTheProposedDestination() {
        assertFalse(PlayerListener.flagsPreventMovement(first, outside, player));
        expect(0, true, null);
        tick();
        expect(0, true, null);
    }

    @Test void canceledExitKeepsTheCurrentClaim() {
        move(first, first);
        move(outside, first);
        expect(0, false, WeatherType.DOWNFALL);
    }

    @Test void redirectedTeleportUsesTheFinalClaim() {
        edit(two, clock, ClaimEdit.SET, "night");
        edit(two, sky, ClaimEdit.SET, "sun");
        tick();
        move(first, second);
        expect(12566, false, WeatherType.CLEAR);
    }

    @Test void acceptedAndVetoedMovesAcrossWorldsAtTheSameCoordinates() {
        move(first, first);
        expect(0, false, WeatherType.DOWNFALL);
        doAnswer(call -> {
            ((PlayerPreClaimBorderEvent) call.getArgument(0)).setCancelled(true);
            return null;
        }).doNothing().when(events).callEvent(any(PlayerPreClaimBorderEvent.class));
        assertTrue(PlayerListener.flagsPreventMovement(outside, current, player));
        tick();
        expect(0, false, WeatherType.DOWNFALL);
        move(outside, outside);
        expect(0, true, null);
    }

    @ParameterizedTest @EnumSource(value = ClaimEdit.class, names = {"UNSET", "DISABLE"})
    void removingFlagsWhileStationaryReleasesOnlyTheChangedProperty(ClaimEdit edit) {
        move(first, first);
        edit(one, clock, edit);
        tick();
        expect(0, true, WeatherType.DOWNFALL);
        edit(one, sky, edit);
        tick();
        expect(0, true, null);
    }

    @Test void aStationarySubclaimTracksEditsAndInheritedValues() {
        two.parent = one;
        move(second, second);
        expect(0, false, WeatherType.DOWNFALL);
        edit(one, clock, ClaimEdit.SET, "noon");
        edit(two, sky, ClaimEdit.DISABLE);
        tick();
        expect(6000, false, null);
        edit(two, clock, ClaimEdit.SET, "midnight");
        edit(two, sky, ClaimEdit.UNSET);
        tick();
        expect(18000, false, WeatherType.DOWNFALL);
        edit(two, clock, ClaimEdit.UNSET);
        tick();
        expect(6000, false, WeatherType.DOWNFALL);
    }

    @Test void unflaggedRespawnWithoutAnOriginReleasesBothProperties() {
        move(first, first);
        events.callEvent(new PlayerPostClaimBorderEvent(player, null, null, null, outside));
        current = outside;
        tick();
        expect(0, true, null);
    }

    @Test void removingBothFlagsDuringReloadReleasesStationaryPlayers() throws Exception {
        move(first, first);
        clock.updateSettings(null);
        sky.updateSettings(null);
        assertTrue(flags.load("{}").isEmpty());
        tick();
        expect(0, true, null);
    }

    @Test void movingBetweenClaimsRestoresTheOriginalPersonalSettingsOnExit() {
        offset = 1234;
        weather = WeatherType.CLEAR;
        edit(two, clock, ClaimEdit.SET, "midnight");
        tick();
        move(first, first);
        expect(0, false, WeatherType.DOWNFALL);
        move(second, second);
        expect(18000, false, WeatherType.CLEAR);
        move(outside, outside);
        expect(1234, true, WeatherType.CLEAR);
    }

    @Test void exitingDoesNotWipeNewerPersonalSettings() {
        move(first, first);
        offset = 500;
        weather = WeatherType.CLEAR;
        move(outside, outside);
        expect(500, false, WeatherType.CLEAR);
    }

    @Test void disconnectBeforeCommitDoesNotApplyTheProposedEnvironment() {
        assertFalse(PlayerListener.flagsPreventMovement(first, outside, player));
        current = first;
        when(player.isOnline()).thenReturn(false);
        tick();
        expect(0, true, null);
    }

    @Test void canceledTeleportCannotGrantCreativeMode() {
        edit(one, modes, ClaimEdit.SET, "creative");
        tick();
        move(first, outside);
        assertEquals(GameMode.SURVIVAL, mode);
        verify(player, never()).setGameMode(any());
    }

    @Test void redirectedTeleportOnlyAppliesTheModeOfTheFinalClaim() {
        edit(one, modes, ClaimEdit.SET, "creative");
        edit(two, modes, ClaimEdit.SET, "spectator");
        tick();
        move(first, second);
        assertEquals(GameMode.SPECTATOR, mode);
        verify(player, never()).setGameMode(GameMode.CREATIVE);
    }

    @Test void leavingRestoresTheDestinationWorldDefaultWithoutMovingThePlayer() {
        edit(one, modes, ClaimEdit.SET, "creative");
        tick();
        move(first, first);
        assertEquals(GameMode.CREATIVE, mode);
        move(outside, outside);
        assertEquals(GameMode.ADVENTURE, mode);
        verify(player, never()).teleport(any(Location.class));
    }

    @Test void activeGamemodeFollowsStationaryEditsAndInheritedOverrides() {
        two.parent = one;
        move(second, second);
        edit(one, modes, ClaimEdit.SET, "creative");
        tick();
        assertEquals(GameMode.CREATIVE, mode);
        edit(two, modes, ClaimEdit.DISABLE);
        tick();
        assertEquals(GameMode.SURVIVAL, mode);
        edit(two, modes, ClaimEdit.UNSET);
        tick();
        assertEquals(GameMode.CREATIVE, mode);
        edit(one, modes, ClaimEdit.UNSET);
        tick();
        assertEquals(GameMode.SURVIVAL, mode);
    }

    @Test void gamemodeBypassUsesTheSamePermissionPrefixAsOtherFlags() {
        when(player.hasPermission("gpflags.bypass.PlayerGamemode")).thenReturn(true);
        edit(one, modes, ClaimEdit.SET, "creative");
        tick();
        move(first, first);
        assertEquals(GameMode.SURVIVAL, mode);
        verify(player, never()).setGameMode(any());
    }

    @Test void refusedModeChangeDoesNotAnnounceSuccess() {
        edit(one, modes, ClaimEdit.SET, "creative");
        tick();
        doNothing().when(player).setGameMode(any());
        move(first, first);
        verify(player).setGameMode(GameMode.CREATIVE);
        messages.verify(() -> MessagingUtil.sendMessage(player, TextMode.Warn, Messages.PlayerGamemode, "creative"), never());
    }

    @Test void refusedRestorationCanBeRetriedAtTheNextBoundary() {
        edit(one, modes, ClaimEdit.SET, "creative");
        move(first, first);
        doNothing().when(player).setGameMode(GameMode.ADVENTURE);
        move(outside, outside);
        assertEquals(GameMode.CREATIVE, mode);
        messages.verify(() -> MessagingUtil.sendMessage(player, TextMode.Warn, Messages.PlayerGamemode, "adventure"), never());
        move(second, second);
        assertEquals(GameMode.SURVIVAL, mode);
    }

    @Test void unrelatedAndSupersedingGameModesSurviveExit() {
        mode = GameMode.CREATIVE;
        edit(one, modes, ClaimEdit.SET, "creative");
        move(first, first);
        move(outside, outside);
        assertEquals(GameMode.CREATIVE, mode);
        mode = GameMode.SURVIVAL;
        move(first, first);
        assertEquals(GameMode.CREATIVE, mode);
        mode = GameMode.SPECTATOR;
        move(outside, outside);
        assertEquals(GameMode.SPECTATOR, mode);
    }

    @Test void removingTheModeDuringReloadUsesTheNewWorldDefault() throws Exception {
        edit(one, modes, ClaimEdit.SET, "creative");
        move(first, first);
        var next = new WorldSettingsManager();
        next.create("home").worldGamemodeDefault = "adventure";
        modes.updateSettings(next);
        assertTrue(flags.load("{}").isEmpty());
        tick();
        assertEquals(GameMode.ADVENTURE, mode);
    }

    @Test void modeChangeTeleportIsStillCheckedTheFollowingTick() {
        edit(one, modes, ClaimEdit.SET, "creative");
        doAnswer(call -> {
            mode = call.getArgument(0);
            if (mode == GameMode.CREATIVE) {
                events.callEvent(new PlayerPostClaimBorderEvent(player, one, null, first, outside));
                current = outside;
            }
            return null;
        }).when(player).setGameMode(any());
        move(first, first);
        assertEquals(GameMode.CREATIVE, mode);
        tick();
        assertEquals(GameMode.ADVENTURE, mode);
    }

    @Test void quitRestoresWithoutChatAndDropsQueuedMoves() {
        edit(one, modes, ClaimEdit.SET, "creative");
        move(first, first);
        assertFalse(PlayerListener.flagsPreventMovement(second, first, player));
        var quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(player);
        plugin.getPlayerListener().onQuit(quit);
        modes.onQuit(quit);
        tick();
        assertEquals(GameMode.SURVIVAL, mode);
        messages.verify(() -> MessagingUtil.sendMessage(player, TextMode.Warn, Messages.PlayerGamemode, "survival"), never());
    }

    @Test void shutdownRestoresAndDiscardsPendingEdits() {
        edit(one, modes, ClaimEdit.SET, "spectator");
        move(first, first);
        edit(one, modes, ClaimEdit.SET, "creative");
        modes.shutdown();
        tick();
        assertEquals(GameMode.SURVIVAL, mode);
        verify(player, never()).setGameMode(GameMode.CREATIVE);
    }

    @Test void failedStatusMessageDoesNotLeaveAnUntrackedMode() {
        edit(one, modes, ClaimEdit.SET, "creative");
        messages.when(() -> MessagingUtil.sendMessage(player, TextMode.Warn, Messages.PlayerGamemode, "creative"))
                .thenThrow(new IllegalStateException("Message delivery failed"));
        move(first, first);
        assertEquals(GameMode.CREATIVE, mode);
        move(outside, outside);
        assertEquals(GameMode.ADVENTURE, mode);
    }

    @Test void clearingDisabledOverridesOnTransferRestoresInheritanceForStationaryPlayers() throws Exception {
        when(claims.getClaims()).thenReturn(List.of(one, two));
        assertTrue(flags.setFlag(FlagManager.DEFAULT_FLAG_ID, clock, true, player, "noon").isSuccess());
        assertTrue(flags.setFlag(FlagManager.DEFAULT_FLAG_ID, sky, true, player, "rain").isSuccess());
        assertTrue(flags.setFlag(FlagManager.DEFAULT_FLAG_ID, modes, true, player, "creative").isSuccess());
        edit(two, clock, ClaimEdit.DISABLE);
        edit(two, sky, ClaimEdit.DISABLE);
        edit(two, modes, ClaimEdit.DISABLE);
        move(second, second);
        expect(0, true, null);
        assertEquals(GameMode.SURVIVAL, mode);
        var transfer = new ClaimTransferEvent(two, UUID.randomUUID());
        for (var definition : List.of(clock, sky, modes)) definition.onClaimTransfer(transfer);
        flags.clearTransferredClaim(two, folder.resolve("flags.yml").toFile());
        tick();
        expect(6000, false, WeatherType.DOWNFALL);
        assertEquals(GameMode.CREATIVE, mode);
    }

    @Test void ownerBypassTracksAChangeInOwnershipEvenWhenFlagsAreKept() {
        when(one.getOwnerID()).thenReturn(id);
        when(player.hasPermission("gpflags.bypass.PlayerGamemode.ownclaim")).thenReturn(true);
        edit(one, modes, ClaimEdit.SET, "creative");
        move(first, first);
        assertEquals(GameMode.SURVIVAL, mode);
        UUID newOwner = UUID.randomUUID();
        modes.onClaimTransfer(new ClaimTransferEvent(one, newOwner));
        when(one.getOwnerID()).thenReturn(newOwner);
        tick();
        assertEquals(GameMode.CREATIVE, mode);
        modes.onClaimTransfer(new ClaimTransferEvent(one, id));
        when(one.getOwnerID()).thenReturn(id);
        tick();
        assertEquals(GameMode.SURVIVAL, mode);
    }

    @Test void accessBypassTracksTrustChangesWithoutMovement() {
        when(player.hasPermission("gpflags.bypass.PlayerGamemode.access")).thenReturn(true);
        edit(one, modes, ClaimEdit.SET, "creative");
        move(first, first);
        assertEquals(GameMode.SURVIVAL, mode);
        var trust = mock(TrustChangedEvent.class);
        when(trust.getClaims()).thenReturn(List.of(one));
        modes.onTrustChanged(trust);
        when(one.checkPermission(player, ClaimPermission.Access, null)).thenReturn(() -> "Denied");
        tick();
        assertEquals(GameMode.CREATIVE, mode);
        modes.onTrustChanged(trust);
        when(one.checkPermission(player, ClaimPermission.Access, null)).thenReturn(null);
        tick();
        assertEquals(GameMode.SURVIVAL, mode);
    }

    @Test void customEnvironmentFlagsCanStillSupplyAConsumerToRestorePlayerState() {
        var custom = new FlagDef_PlayerTime(flags, plugin) {
            @Override protected Consumer<Player> capture(Player target) {
                return restored -> restored.setPlayerTime(321L, true);
            }
        };
        current = first;
        edit(one, custom, ClaimEdit.SET, "noon");
        tick();
        assertEquals(6000, offset);
        edit(one, custom, ClaimEdit.UNSET);
        tick();
        assertEquals(321, offset);
        assertTrue(relative);
    }
}
