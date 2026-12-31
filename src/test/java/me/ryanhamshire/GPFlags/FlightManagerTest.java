package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.FlagManager.ClaimEdit;
import me.ryanhamshire.GPFlags.event.PlayerPostClaimBorderEvent;
import me.ryanhamshire.GPFlags.event.PlayerPreClaimBorderEvent;
import me.ryanhamshire.GPFlags.flags.*;
import me.ryanhamshire.GPFlags.listener.PlayerListener;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlightManagerTest {
    @TempDir Path folder;
    final GPFlags plugin = mock(GPFlags.class);
    final UUID id = UUID.randomUUID();
    final Player player = mock(Player.class);
    final World home = mock(World.class), other = mock(World.class);
    final Location inside = new Location(home, 5, 64, 7);
    final Location outside = new Location(other, 5, 64, 7);
    final Claim claim = mock(Claim.class);
    final DataStore claims = mock(DataStore.class);
    final PluginManager events = mock(PluginManager.class);
    final List<Runnable> later = new ArrayList<>();
    final FlightManager flight = new FlightManager();
    Location current = inside;
    boolean canFly;
    GriefPrevention previous;
    MockedStatic<Bukkit> bukkit;
    MockedStatic<GPFlags> gp;
    MockedStatic<MessagingUtil> messages;
    FlagManager flags;
    FlagDefinition ownerFly;

    @BeforeEach void setup() {
        previous = GriefPrevention.instance;
        GriefPrevention.instance = mock(GriefPrevention.class);
        GriefPrevention.instance.dataStore = claims;
        when(GriefPrevention.instance.claimsEnabledForWorld(any())).thenReturn(true);
        when(claims.getPlayerData(id)).thenReturn(mock(PlayerData.class));
        when(claims.getClaimAt(eq(inside), eq(false), any())).thenReturn(claim);
        when(claim.getID()).thenReturn(42L);
        when(claim.getOwnerID()).thenReturn(id);
        when(claim.getGreaterBoundaryCorner()).thenReturn(inside);
        when(claim.contains(inside, false, false)).thenReturn(true);
        when(home.getName()).thenReturn("home");
        when(other.getName()).thenReturn("other");
        when(home.getPlayers()).thenReturn(List.of(player));
        var ground = mock(Block.class);
        var solid = mock(Material.class);
        when(solid.isSolid()).thenReturn(true);
        when(ground.getType()).thenReturn(solid);
        when(ground.getRelative(BlockFace.DOWN)).thenReturn(ground);
        when(ground.getY()).thenReturn(63);
        for (World world : List.of(home, other)) {
            when(world.getMaxHeight()).thenReturn(320);
            when(world.getBlockAt(any(Location.class))).thenReturn(ground);
        }
        when(player.getUniqueId()).thenReturn(id);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.isOnline()).thenReturn(true);
        when(player.getLocation()).thenAnswer(call -> current);
        when(player.getAllowFlight()).thenAnswer(call -> canFly);
        doAnswer(call -> { canFly = call.getArgument(0); return null; }).when(player).setAllowFlight(anyBoolean());

        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getServer).thenReturn(mock(Server.class, RETURNS_DEEP_STUBS));
        bukkit.when(Bukkit::getPluginManager).thenReturn(events);
        bukkit.when(Bukkit::getLogger).thenReturn(mock(java.util.logging.Logger.class));
        bukkit.when(Bukkit::getWorlds).thenReturn(List.of(home, other));
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
        var scheduler = mock(BukkitScheduler.class);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenAnswer(call -> {
            later.add(call.getArgument(1));
            return null;
        });
        gp = mockStatic(GPFlags.class);
        gp.when(GPFlags::getInstance).thenReturn(plugin);
        messages = mockStatic(MessagingUtil.class);
        flags = new FlagManager();
        when(plugin.getFlagManager()).thenReturn(flags);
        ownerFly = new FlagDef_OwnerFly(flags, plugin);
        flags.registerFlagDefinition(ownerFly);
    }

    @AfterEach void reset() {
        FlightManager.shutdown();
        GriefPrevention.instance = previous;
        if (messages != null) messages.close();
        if (gp != null) gp.close();
        if (bukkit != null) bukkit.close();
    }

    void edit(FlagDefinition definition, ClaimEdit edit) {
        assertTrue(flags.editClaimFlag(folder.resolve("flags.yml").toFile(), claim, definition, edit, player).isSuccess());
    }

    void tick() {
        var tasks = List.copyOf(later);
        later.clear();
        tasks.forEach(Runnable::run);
    }

    @ParameterizedTest @EnumSource(value = ClaimEdit.class, names = {"UNSET", "DISABLE"})
    void removingAnActiveGrantWhileStandingStillEndsFlight(ClaimEdit edit) {
        edit(ownerFly, ClaimEdit.SET);
        assertTrue(canFly);
        edit(ownerFly, edit);
        tick();
        assertFalse(canFly);
        verify(player).setFlying(false);
    }

    @Test void removingOneGrantKeepsAnotherUntilItsOwnRemoval() {
        var members = new FlagDef_OwnerMemberFly(flags, plugin);
        edit(ownerFly, ClaimEdit.SET);
        edit(members, ClaimEdit.SET);
        edit(ownerFly, ClaimEdit.UNSET);
        tick();
        assertTrue(canFly);
        edit(members, ClaimEdit.UNSET);
        tick();
        assertFalse(canFly);
    }

    @Test void crossingWorldsAtIdenticalCoordinatesStillChecksAccessAndReleasesFlight() {
        edit(ownerFly, ClaimEdit.SET);
        assertTrue(canFly);
        doAnswer(call -> {
            PlayerPreClaimBorderEvent event = call.getArgument(0);
            assertSame(claim, event.getClaimFrom());
            assertNull(event.getClaimTo());
            event.setCancelled(true);
            return null;
        }).doNothing().when(events).callEvent(any(PlayerPreClaimBorderEvent.class));
        doAnswer(call -> { flight.onEnterNewClaim(call.getArgument(0)); return null; })
                .when(events).callEvent(any(PlayerPostClaimBorderEvent.class));
        assertFalse(PlayerListener.flagsPreventMovement(inside.clone().add(.25, 0, .25), inside, player));
        verifyNoInteractions(events);
        assertTrue(PlayerListener.flagsPreventMovement(outside, inside, player));
        verify(events, never()).callEvent(any(PlayerPostClaimBorderEvent.class));
        assertTrue(canFly);
        assertFalse(PlayerListener.flagsPreventMovement(outside, inside, player));
        current = outside;
        tick();
        verify(events).callEvent(any(PlayerPostClaimBorderEvent.class));
        assertFalse(canFly);
    }

    @Test void movingBetweenUnclaimedWorldsStillAppliesTheDestinationWorldFlag() {
        current = outside;
        when(claims.getClaimAt(eq(inside), eq(false), any())).thenReturn(null);
        var permission = new FlagDef_PermissionFly(flags, plugin);
        when(player.hasPermission("gpflags.bypass.PermissionFly")).thenReturn(true);
        assertTrue(flags.setFlag(home.getName(), permission, true, player).isSuccess());
        doAnswer(call -> {
            PlayerPostClaimBorderEvent event = call.getArgument(0);
            assertNull(event.getClaimFrom());
            assertNull(event.getClaimTo());
            flight.onEnterNewClaim(event);
            return null;
        }).when(events).callEvent(any(PlayerPostClaimBorderEvent.class));
        assertFalse(PlayerListener.flagsPreventMovement(inside, outside, player));
        current = inside;
        tick();
        assertTrue(canFly);
        assertTrue(flags.unSetFlag(home.getName(), permission).isSuccess());
        FlightManager.refreshGrants();
        assertFalse(canFly);
    }

    @Test void aCancelledOrRedirectedTeleportDoesNotGrantFlightAtTheWrongDestination() {
        current = outside;
        edit(ownerFly, ClaimEdit.SET);
        flight.onEnterNewClaim(new PlayerPostClaimBorderEvent(player, null, claim, outside, inside));
        tick();
        assertFalse(canFly);
    }

    @Test void delayedCheckNeverGrantsFlightToADisconnectedPlayer() {
        current = outside;
        edit(ownerFly, ClaimEdit.SET);
        flight.onEnterNewClaim(new PlayerPostClaimBorderEvent(player, null, claim, outside, inside));
        current = inside;
        when(player.isOnline()).thenReturn(false);
        tick();
        assertFalse(canFly);
    }

    @Test void passingThroughAnOwnerClaimKeepsPreexistingFlight() {
        canFly = true;
        edit(ownerFly, ClaimEdit.SET);
        flight.onEnterNewClaim(new PlayerPostClaimBorderEvent(player, claim, null, inside, outside));
        current = outside;
        tick();
        assertTrue(canFly);
        verify(player, never()).setAllowFlight(anyBoolean());
    }

    @Test void aVehicleExitInUnflaggedLandDoesNotDisableUnrelatedFlight() {
        canFly = true;
        FlightManager.managePlayerFlight(player, null, inside);
        assertTrue(canFly);
    }

    @Test void explicitNoFlightStillOverridesUnrelatedFlight() {
        canFly = true;
        edit(new FlagDef_NoFlight(flags, plugin), ClaimEdit.SET);
        assertFalse(canFly);
    }

    @Test void recheckingTheSameLocationDoesNotRevokeUntilThePermissionExpires() {
        var permission = new FlagDef_PermissionFly(flags, plugin);
        when(player.hasPermission("gpflags.bypass.PermissionFly")).thenReturn(true);
        edit(permission, ClaimEdit.SET);
        assertTrue(canFly);
        FlightManager.refreshGrants();
        assertTrue(canFly);
        when(player.hasPermission("gpflags.bypass.PermissionFly")).thenReturn(false);
        FlightManager.refreshGrants();
        assertFalse(canFly);
        verify(player).setAllowFlight(true);
        verify(player).setAllowFlight(false);
    }

    @Test void failedSaveKeepsFlightAndRemovingTheFlagOnReloadReleasesIt() throws Exception {
        edit(ownerFly, ClaimEdit.SET);
        assertFalse(flags.editClaimFlag(folder.toFile(), claim, ownerFly, ClaimEdit.UNSET, player).isSuccess());
        FlightManager.refreshGrants();
        assertTrue(canFly);
        assertTrue(flags.load("{}").isEmpty());
        FlightManager.refreshGrants();
        assertFalse(canFly);
    }

    @Test void externalRemovalIsNotOverriddenByThePeriodicCheck() {
        edit(ownerFly, ClaimEdit.SET);
        canFly = false;
        FlightManager.refreshGrants();
        assertFalse(canFly);
        canFly = true;
        current = outside;
        FlightManager.refreshGrants();
        assertTrue(canFly);
    }

    @Test void quitReleasesAGrantAndRejoiningUsesTheCurrentClaim() {
        edit(ownerFly, ClaimEdit.SET);
        var quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(player);
        flight.onQuit(quit);
        assertFalse(canFly);
        flight.onEnterNewClaim(new PlayerPostClaimBorderEvent(player, null, claim, null, inside));
        tick();
        assertTrue(canFly);
        FlightManager.shutdown();
        assertFalse(canFly);
        canFly = true;
        FlightManager.shutdown();
        assertTrue(canFly);
    }

    @ParameterizedTest @EnumSource(value = GameMode.class, names = {"CREATIVE", "SPECTATOR"})
    void switchingToAGameModeWithFlightPreservesItsAbilities(GameMode mode) {
        edit(ownerFly, ClaimEdit.SET);
        when(player.getGameMode()).thenReturn(mode);
        current = outside;
        FlightManager.refreshGrants();
        FlightManager.shutdown();
        assertTrue(canFly);
        verify(player, never()).setFlying(false);
    }
}
