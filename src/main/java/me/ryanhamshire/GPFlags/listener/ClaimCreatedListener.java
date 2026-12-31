package me.ryanhamshire.GPFlags.listener;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.events.ClaimCreatedEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

public class ClaimCreatedListener implements Listener {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onClaimCreate(ClaimCreatedEvent event) {
        FlagManager manager = GPFlags.getInstance().getFlagManager();
        Claim claim = event.getClaim();
        for (Flag flag : manager.getFlags(FlagManager.DEFAULT_FLAG_ID)) {
            if (!flag.getSet()) continue;
            String name = flag.getFlagDefinition().getName();
            if (manager.getEffectiveFlag(claim.getLesserBoundaryCorner(), name, claim) == flag) {
                flag.getFlagDefinition().onFlagSet(claim, flag.parameters);
            }
        }
    }
}
