package me.ryanhamshire.GPFlags.listener;

import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.WorldSettings;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.events.ClaimTransferEvent;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.io.IOException;
import java.util.logging.Level;

public class ClaimTransferListener implements Listener {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTransferClaim(ClaimTransferEvent event) {
        Claim claim = event.getClaim();
        if (event.isCancelled() || claim.isAdminClaim() || event.getNewOwner() == null
                || event.getNewOwner().equals(claim.getOwnerID())) return;
        World world = claim.getLesserBoundaryCorner().getWorld();
        if (world == null) return;

        GPFlags plugin = GPFlags.getInstance();
        WorldSettings settings = plugin.getWorldSettingsManager().get(world);
        if (!settings.clearFlagsOnTransferClaim) return;
        try {
            plugin.getFlagManager().clearTransferredClaim(claim);
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Could not clear flags for transferred claim " + claim.getID(), error);
        }
    }
}
