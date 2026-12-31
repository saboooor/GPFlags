package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.flags.*;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.UUID;

import static org.mockito.Mockito.*;

class ClaimCommandTest {
    final GPFlags plugin = mock(GPFlags.class);
    final FlagManager flags = mock(FlagManager.class);
    final Claim source = mock(Claim.class);
    final Claim destination = mock(Claim.class);
    final Player player = mock(Player.class);
    final Server server = mock(Server.class);
    final ConsoleCommandSender console = mock(ConsoleCommandSender.class);
    final UUID id = UUID.randomUUID();
    MockedStatic<Bukkit> bukkit;
    MockedStatic<MessagingUtil> messages;
    GriefPrevention previous;

    @BeforeEach void setup() {
        previous = GriefPrevention.instance;
        GriefPrevention.instance = mock(GriefPrevention.class);
        GriefPrevention.instance.dataStore = mock(DataStore.class);
        when(GriefPrevention.instance.dataStore.getPlayerData(id)).thenReturn(mock(PlayerData.class));
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("Guest");
        when(player.isOnline()).thenReturn(true);
        when(source.getOwnerName()).thenReturn("Taylor");
        when(destination.getOwnerName()).thenReturn("Riley");
        when(server.getConsoleSender()).thenReturn(console);
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getServer).thenReturn(server);
        messages = mockStatic(MessagingUtil.class);
    }

    @AfterEach void close() {
        GriefPrevention.instance = previous;
        if (messages != null) messages.close();
        if (bukkit != null) bukkit.close();
    }

    @Test void playerCommandsUseThePlayerAndTheCorrespondingClaim() {
        var enter = new FlagDef_EnterPlayerCommand(flags, plugin);
        var exit = new FlagDef_ExitPlayerCommand(flags, plugin);
        enter.onChangeClaim(player, null, null, source, destination, null, new Flag(enter, "visit %owner%;tell %name% %uuid%"));
        exit.onChangeClaim(player, null, null, source, destination, new Flag(exit, "leave %owner%"), null);
        verify(server).dispatchCommand(player, "visit Riley");
        verify(server).dispatchCommand(player, "tell Guest " + id);
        verify(server).dispatchCommand(player, "leave Taylor");
        verify(server, never()).dispatchCommand(eq(console), anyString());
    }

    @Test void memberExitUsesSourceAccessEvenWhenTheNextClaimDeniesAccess() {
        when(destination.checkPermission(player, ClaimPermission.Access, null)).thenReturn(() -> "Denied");
        var exit = new FlagDef_ExitCommand_Members(flags, plugin);
        exit.onChangeClaim(player, null, null, source, destination, new Flag(exit, "leave %owner%"), null);
        verify(server).dispatchCommand(console, "leave Taylor");
    }

    @Test void leavingForWildernessDoesNotMakeAVisitorAMember() {
        when(source.checkPermission(player, ClaimPermission.Access, null)).thenReturn(() -> "Denied");
        var exit = new FlagDef_ExitCommand_Members(flags, plugin);
        exit.onChangeClaim(player, null, null, source, null, new Flag(exit, "leave"), null);
        verify(server, never()).dispatchCommand(any(), anyString());
    }

    @Test void ownersAreMatchedByIdEvenAfterANameChange() {
        when(source.getOwnerID()).thenReturn(id);
        when(destination.getOwnerID()).thenReturn(id);
        var enter = new FlagDef_EnterCommand_Owner(flags, plugin);
        var exit = new FlagDef_ExitCommand_Owner(flags, plugin);
        enter.onChangeClaim(player, null, null, source, destination, null, new Flag(enter, "enter %name%"));
        exit.onChangeClaim(player, null, null, source, destination, new Flag(exit, "exit %name%"), null);
        verify(server).dispatchCommand(console, "enter Guest");
        verify(server).dispatchCommand(console, "exit Guest");
    }

    @Test void matchingAFormerNameIsInsufficientForOwnerCommands() {
        when(source.getOwnerID()).thenReturn(UUID.randomUUID());
        when(source.getOwnerName()).thenReturn("Guest");
        var exit = new FlagDef_ExitCommand_Owner(flags, plugin);
        exit.onChangeClaim(player, null, null, source, destination, new Flag(exit, "exit"), null);
        verify(server, never()).dispatchCommand(any(), anyString());
    }

    @Test void memberEntryRequiresAnAccessibleDestinationClaim() {
        when(destination.checkPermission(player, ClaimPermission.Access, null)).thenReturn(() -> "Denied");
        var enter = new FlagDef_EnterCommand_Members(flags, plugin);
        enter.onChangeClaim(player, null, null, source, destination, null, new Flag(enter, "enter"));
        enter.onChangeClaim(player, null, null, source, null, null, new Flag(enter, "enter"));
        verify(server, never()).dispatchCommand(any(), anyString());
        enter.onChangeClaim(player, null, null, destination, source, null, new Flag(enter, "enter"));
        verify(server).dispatchCommand(console, "enter");
    }

    @Test void consoleCommandBypassAppliesToOwnersAndMembers() {
        when(player.hasPermission("gpflags.bypass.entercommand")).thenReturn(true);
        when(player.hasPermission("gpflags.bypass.exitcommand")).thenReturn(true);
        when(destination.getOwnerID()).thenReturn(id);
        var enter = new FlagDef_EnterCommand_Owner(flags, plugin);
        var exit = new FlagDef_ExitCommand_Members(flags, plugin);
        enter.onChangeClaim(player, null, null, source, destination, null, new Flag(enter, "enter"));
        exit.onChangeClaim(player, null, null, source, destination, new Flag(exit, "exit"), null);
        verify(server, never()).dispatchCommand(any(), anyString());
    }

    @Test void onlyTemplateSeparatorsStartNewCommands() {
        when(destination.getOwnerName()).thenReturn("Team;Blue");
        var enter = new FlagDef_EnterCommand(flags, plugin);
        enter.onChangeClaim(player, null, null, source, destination, null, new Flag(enter, "visit %owner%"));
        verify(server).dispatchCommand(console, "visit Team;Blue");
        verify(server, times(1)).dispatchCommand(any(), anyString());
    }

    @Test void consoleCommandsKeepTheConsoleAndIgnoreBlankSegments() {
        var enter = new FlagDef_EnterCommand(flags, plugin);
        var exit = new FlagDef_ExitCommand(flags, plugin);
        enter.onChangeClaim(player, null, null, source, destination, null, new Flag(enter, "enter %name%;; greet %owner% ;"));
        exit.onChangeClaim(player, null, null, source, destination, new Flag(exit, "leave %owner%"), null);
        verify(server).dispatchCommand(console, "enter Guest");
        verify(server).dispatchCommand(console, "greet Riley");
        verify(server).dispatchCommand(console, "leave Taylor");
        verify(server, times(3)).dispatchCommand(any(), anyString());
    }

    @Test void commandListsStopIfAnEarlierCommandDisconnectsThePlayer() {
        var enter = new FlagDef_EnterCommand(flags, plugin);
        when(server.dispatchCommand(console, "first")).thenAnswer(call -> {
            when(player.isOnline()).thenReturn(false);
            return true;
        });
        enter.onChangeClaim(player, null, null, source, destination, null, new Flag(enter, "first;second"));
        verify(server).dispatchCommand(console, "first");
        verify(server, never()).dispatchCommand(console, "second");
    }
}
