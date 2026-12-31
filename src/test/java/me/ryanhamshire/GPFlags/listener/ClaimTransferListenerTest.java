package me.ryanhamshire.GPFlags.listener;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.events.ClaimTransferEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.mockito.Mockito.*;

class ClaimTransferListenerTest {
    @Test void clearingIsOptInAndOnlyForARealOwnershipChange() throws Exception {
        var listener = new ClaimTransferListener();
        var plugin = mock(GPFlags.class);
        var settingsManager = mock(WorldSettingsManager.class);
        var settings = new WorldSettings();
        var flags = mock(FlagManager.class);
        var claim = mock(Claim.class);
        var world = mock(World.class);
        var owner = UUID.randomUUID();
        var recipient = UUID.randomUUID();
        when(plugin.getFlagManager()).thenReturn(flags);
        when(plugin.getWorldSettingsManager()).thenReturn(settingsManager);
        when(settingsManager.get(world)).thenReturn(settings);
        when(claim.getLesserBoundaryCorner()).thenReturn(new Location(world, 0, 0, 0));
        when(claim.getOwnerID()).thenReturn(owner);
        try (var gp = mockStatic(GPFlags.class)) {
            gp.when(GPFlags::getInstance).thenReturn(plugin);
            listener.onTransferClaim(new ClaimTransferEvent(claim, recipient));
            settings.clearFlagsOnTransferClaim = true;
            listener.onTransferClaim(new ClaimTransferEvent(claim, owner));
            listener.onTransferClaim(new ClaimTransferEvent(claim, null));
            var cancelled = new ClaimTransferEvent(claim, recipient);
            cancelled.setCancelled(true);
            listener.onTransferClaim(cancelled);
            when(claim.isAdminClaim()).thenReturn(true);
            listener.onTransferClaim(new ClaimTransferEvent(claim, recipient));
            verifyNoInteractions(flags);
            when(claim.isAdminClaim()).thenReturn(false);
            listener.onTransferClaim(new ClaimTransferEvent(claim, recipient));
            verify(flags).clearTransferredClaim(claim);
        }
    }
}
