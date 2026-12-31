package me.ryanhamshire.GPFlags.listener;

import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.event.PlayerPostClaimBorderEvent;
import me.ryanhamshire.GPFlags.event.PlayerPreClaimBorderEvent;
import me.ryanhamshire.GPFlags.flags.FlagDef_EnterCommand;
import me.ryanhamshire.GPFlags.flags.FlagDef_ExitCommand;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.events.ClaimCreatedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimModifiedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimResizeEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClaimArrivalTest {
    final GPFlags plugin = mock(GPFlags.class);
    final Server server = mock(Server.class);
    final PluginManager events = mock(PluginManager.class);
    final Player player = mock(Player.class);
    final UUID id = UUID.randomUUID();
    final World world = mock(World.class);
    final Location outside = new Location(world, 0, 65, 0);
    final Location first = new Location(world, 5, 65, 0);
    final Location second = new Location(world, 10, 65, 0);
    final Claim one = mock(Claim.class), two = mock(Claim.class);
    final DataStore claims = mock(DataStore.class);
    final List<Runnable> queue = new ArrayList<>();
    final List<String> commands = new ArrayList<>();
    Location current = outside;
    GriefPrevention previous;
    MockedStatic<Bukkit> bukkit;
    MockedStatic<GPFlags> gp;
    MockedStatic<MessagingUtil> messages;
    FlagManager flags;
    FlagDef_EnterCommand enter;
    FlagDef_ExitCommand exit;

    @BeforeEach void setup() {
        previous = GriefPrevention.instance;
        GriefPrevention.instance = mock(GriefPrevention.class);
        GriefPrevention.instance.dataStore = claims;
        when(GriefPrevention.instance.claimsEnabledForWorld(world)).thenReturn(true);
        when(world.getName()).thenReturn("world");
        when(world.getMaxHeight()).thenReturn(320);
        when(one.getID()).thenReturn(1L);
        when(two.getID()).thenReturn(2L);
        when(claims.getClaim(1L)).thenReturn(one);
        when(claims.getClaim(2L)).thenReturn(two);
        when(claims.getClaimAt(eq(first), eq(false), any())).thenReturn(one);
        when(claims.getClaimAt(eq(second), eq(false), any())).thenReturn(two);
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("Guest");
        when(player.isOnline()).thenReturn(true);
        when(player.getLocation()).thenAnswer(call -> current);
        when(server.getPluginManager()).thenReturn(events);
        var console = mock(ConsoleCommandSender.class);
        when(server.getConsoleSender()).thenReturn(console);
        when(server.dispatchCommand(eq(console), anyString())).thenAnswer(call -> commands.add(call.getArgument(1)));
        var scheduler = mock(BukkitScheduler.class);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), eq(1L))).thenAnswer(call -> {
            queue.add(call.getArgument(1));
            return null;
        });
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getServer).thenReturn(server);
        bukkit.when(Bukkit::getPluginManager).thenReturn(events);
        bukkit.when(Bukkit::getWorlds).thenReturn(List.of(world));
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
        gp = mockStatic(GPFlags.class);
        gp.when(GPFlags::getInstance).thenReturn(plugin);
        messages = mockStatic(MessagingUtil.class);
        flags = new FlagManager();
        when(plugin.getFlagManager()).thenReturn(flags);
        when(plugin.getPlayerListener()).thenReturn(new PlayerListener());
        enter = new FlagDef_EnterCommand(flags, plugin);
        exit = new FlagDef_ExitCommand(flags, plugin);
        flags.registerFlagDefinition(enter);
        flags.registerFlagDefinition(exit);
        for (String claim : List.of("1", "2")) {
            assertTrue(flags.setFlag(claim, enter, true, player, "enter " + claim).isSuccess());
            assertTrue(flags.setFlag(claim, exit, true, player, "exit " + claim).isSuccess());
        }
        doAnswer(call -> {
            PlayerPostClaimBorderEvent border = call.getArgument(0);
            exit.onPostMove(border);
            enter.onPostMove(border);
            return null;
        }).when(events).callEvent(any(PlayerPostClaimBorderEvent.class));
    }

    @AfterEach void close() {
        GriefPrevention.instance = previous;
        if (messages != null) messages.close();
        if (gp != null) gp.close();
        if (bukkit != null) bukkit.close();
    }

    void tick() {
        var tasks = List.copyOf(queue);
        queue.clear();
        tasks.forEach(Runnable::run);
    }

    void propose(Location to) {
        assertFalse(PlayerListener.flagsPreventMovement(to, current, player));
    }

    @Test void canceledTeleportNeverRunsEntryOrExitCommands() {
        current = first;
        propose(second);
        tick();
        assertEquals(List.of(), commands);
    }

    @Test void redirectedTeleportUsesOnlyTheActualDestination() {
        propose(first);
        current = second;
        tick();
        assertEquals(List.of("enter 2"), commands);
    }

    @Test void multipleMovesInATickUseTheFirstOriginAndLastDestination() {
        current = first;
        propose(outside);
        current = outside;
        propose(second);
        current = second;
        assertTrue(commands.isEmpty());
        tick();
        assertEquals(List.of("exit 1", "enter 2"), commands);
    }

    @Test void roundTripBeforeTheNextTickRunsNothing() {
        propose(first);
        current = first;
        propose(outside);
        current = outside;
        tick();
        assertTrue(commands.isEmpty());
    }

    @Test void removingACommandBeforeArrivalPreventsItsUse() {
        propose(first);
        current = first;
        assertTrue(flags.unSetFlag("1", enter).isSuccess());
        tick();
        assertTrue(commands.isEmpty());
    }

    @Test void reconnectDoesNotInheritThePriorSessionsCommands() {
        propose(first);
        current = first;
        var replacement = mock(Player.class);
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(replacement);
        tick();
        assertTrue(commands.isEmpty());
    }

    @Test void passengerVetoRemainsSynchronousAndPreventsTheWholeGroupMoving() {
        var passenger = mock(Player.class);
        doAnswer(call -> {
            PlayerPreClaimBorderEvent event = call.getArgument(0);
            if (event.getPlayer() == passenger) event.setCancelled(true);
            return null;
        }).when(events).callEvent(any(PlayerPreClaimBorderEvent.class));
        assertTrue(PlayerListener.flagsPreventMovement(first, outside, Set.of(player, passenger)));
        assertTrue(queue.isEmpty());
        verify(events, never()).callEvent(any(PlayerPostClaimBorderEvent.class));
    }

    @Test void shortTeleportRedirectedAcrossAClaimBorderStillChecksArrival() {
        current = first;
        var event = mock(PlayerTeleportEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getFrom()).thenReturn(current);
        when(event.getTo()).thenReturn(current.clone().add(0.1, 0, 0));
        plugin.getPlayerListener().onTeleport(event);
        current = second;
        tick();
        assertEquals(List.of("exit 1", "enter 2"), commands);
    }

    @Test void joinAndSpawnTeleportUseOnlyTheSettledSpawnPoint() {
        current = first;
        var join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(player);
        plugin.getPlayerListener().onLogin(join);
        propose(second);
        current = second;
        tick();
        assertEquals(List.of("enter 2"), commands);
    }

    @Test void respawnReplacesAnyPreviousOrigin() {
        current = first;
        propose(outside);
        var respawn = mock(PlayerRespawnEvent.class);
        when(respawn.getPlayer()).thenReturn(player);
        when(respawn.getRespawnLocation()).thenReturn(outside);
        plugin.getPlayerListener().onRespawn(respawn);
        current = second;
        tick();
        assertEquals(List.of("enter 2"), commands);
    }

    @Test void delayedBedCheckIgnoresAReconnectedPlayer() {
        var leave = mock(PlayerBedLeaveEvent.class);
        when(leave.getPlayer()).thenReturn(player);
        plugin.getPlayerListener().onLeaveBed(leave);
        current = first;
        var replacement = mock(Player.class);
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(replacement);
        tick();
        verify(events, never()).callEvent(any(PlayerPreClaimBorderEvent.class));
        verify(player, never()).teleport(any(Location.class));
    }

    @Test void shutdownDropsAllPendingArrivals() {
        propose(first);
        current = first;
        plugin.getPlayerListener().shutdown();
        tick();
        assertTrue(commands.isEmpty());
    }

    @Test void commandTriggeredMovementGetsItsOwnArrivalCheck() {
        when(server.dispatchCommand(any(), eq("enter 1"))).thenAnswer(call -> {
            commands.add("enter 1");
            propose(second);
            current = second;
            return true;
        });
        propose(first);
        current = first;
        tick();
        assertEquals(List.of("enter 1"), commands);
        tick();
        assertEquals(List.of("enter 1", "exit 1", "enter 2"), commands);
    }

    @Test void bothResizeEventTypesNotifyEveryAffectedPlayer() {
        var other = mock(Player.class);
        UUID otherId = UUID.randomUUID();
        when(other.getUniqueId()).thenReturn(otherId);
        when(other.isOnline()).thenReturn(true);
        when(other.getLocation()).thenReturn(second);
        when(other.getName()).thenReturn("Friend");
        bukkit.when(() -> Bukkit.getPlayer(otherId)).thenReturn(other);
        when(world.getPlayers()).thenReturn(List.of(player, other));
        when(one.getGreaterBoundaryCorner()).thenReturn(first);
        when(one.contains(first, false, false)).thenReturn(true);
        when(two.contains(second, false, false)).thenReturn(true);
        when(claims.getClaimAt(eq(first), eq(false), any())).thenReturn(null);
        current = first;
        new ClaimResizeListener().onClaimResize(new ClaimResizeEvent(one, two, player));
        assertTrue(commands.isEmpty());
        tick();
        assertEquals(List.of("exit 1", "enter 2"), commands);
        commands.clear();
        new ClaimModifiedListener().onClaimResize(new ClaimModifiedEvent(one, two, player));
        assertTrue(commands.isEmpty());
        tick();
        assertEquals(List.of("exit 1", "enter 2"), commands);
    }

    @Test void creatingAClaimDoesNotActivateDisabledDefaults() {
        var definition = spy(new FlagDef_EnterCommand(flags, plugin));
        assertTrue(flags.setFlag(FlagManager.DEFAULT_FLAG_ID, definition, false, player).isSuccess());
        when(one.getLesserBoundaryCorner()).thenReturn(first);
        new ClaimCreatedListener().onClaimCreate(new ClaimCreatedEvent(one, player));
        verify(definition, never()).onFlagSet(eq(one), any());
    }

    @Test void newClaimsApplyActiveDefaultsUnlessAParentOverridesThem() {
        var definition = spy(new FlagDef_EnterCommand(flags, plugin));
        assertTrue(flags.setFlag(FlagManager.DEFAULT_FLAG_ID, definition, true, player, "default").isSuccess());
        Claim created = mock(Claim.class);
        when(created.getID()).thenReturn(3L);
        when(created.getLesserBoundaryCorner()).thenReturn(first);
        var listener = new ClaimCreatedListener();
        listener.onClaimCreate(new ClaimCreatedEvent(created, player));
        verify(definition).onFlagSet(created, "default");
        clearInvocations(definition);
        created.parent = one;
        listener.onClaimCreate(new ClaimCreatedEvent(created, player));
        verify(definition, never()).onFlagSet(eq(created), any());
    }

    @Test void aResizeWhoseChangesDoNotStickPublishesNoBoundary() {
        current = first;
        when(world.getPlayers()).thenReturn(List.of(player));
        when(one.getGreaterBoundaryCorner()).thenReturn(first);
        when(one.contains(first, false, false)).thenReturn(true);
        new ClaimResizeListener().onClaimResize(new ClaimResizeEvent(one, two, player));
        tick();
        assertTrue(commands.isEmpty());
    }

    @Test void growingASubclaimUsesItsParentAsTheOrigin() {
        current = second;
        var original = mock(Claim.class);
        when(original.getGreaterBoundaryCorner()).thenReturn(first);
        original.parent = one;
        two.parent = one;
        when(world.getPlayers()).thenReturn(List.of(player));
        when(two.contains(second, false, false)).thenReturn(true);
        new ClaimResizeListener().onClaimResize(new ClaimResizeEvent(original, two, player));
        tick();
        assertEquals(List.of("exit 1", "enter 2"), commands);
    }
}
