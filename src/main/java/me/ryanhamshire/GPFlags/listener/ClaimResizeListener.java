package me.ryanhamshire.GPFlags.listener;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.flags.FlagDef_ChangeBiome;
import me.ryanhamshire.GPFlags.flags.FlagDefinition;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.events.ClaimResizeEvent;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

public class ClaimResizeListener implements Listener {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onClaimResize(ClaimResizeEvent event) {
        Claim claimTo = event.getTo();
        Claim claimFrom = event.getFrom();
        World world = claimFrom.getGreaterBoundaryCorner().getWorld();
        if (world == null) return;
        GPFlags.getInstance().getPlayerListener().checkResize(world, claimFrom, claimTo);
        // Deal with claims
        FlagManager manager = GPFlags.getInstance().getFlagManager();
        Flag keepLoaded = manager.getRawClaimFlag(claimFrom, "KeepLoaded");
        if (keepLoaded != null) {
            FlagDefinition def = manager.getFlagDefinitionByName("KeepLoaded");
            if (def != null && keepLoaded.getSet()) {
                def.onFlagUnset(claimFrom);
                def.onFlagSet(claimTo, null);
            }
        }

        Flag changeBiome = manager.getRawClaimFlag(claimFrom, "ChangeBiome");
        if (changeBiome != null && changeBiome.getSet()) {
            FlagDefinition def = manager.getFlagDefinitionByName("ChangeBiome");
            if (def instanceof FlagDef_ChangeBiome) {
                ((FlagDef_ChangeBiome) def).resize(claimFrom, claimTo, changeBiome.getParameters());
            }
        }

    }
}
