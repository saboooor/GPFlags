package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.WorldSettingsManager;
import me.ryanhamshire.GPFlags.event.PlayerPostClaimBorderEvent;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;
import java.util.function.Consumer;

/** A personal time or weather override, active only in the player's current claim. */
public abstract class PlayerEnvironmentFlagDefinition extends PlayerMovementFlagDefinition {
    private static class OverrideState {
        final Flag applied;
        final Consumer<Player> restore;

        OverrideState(Flag applied, Consumer<Player> restore) {
            this.applied = applied;
            this.restore = restore;
        }
    }

    private final Map<UUID, OverrideState> active = new HashMap<>();
    private final Set<UUID> moving = new HashSet<>();
    private final Set<Long> edited = new HashSet<>();
    private boolean refreshAll;
    private boolean scheduled;

    protected PlayerEnvironmentFlagDefinition(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    protected abstract boolean matches(Player player, Flag flag);
    protected abstract Consumer<Player> capture(Player player);
    protected abstract void apply(Player player, Flag flag);

    @Override
    @EventHandler
    public void onPostMove(PlayerPostClaimBorderEvent event) {
        // A respawn can have no origin and no destination flag, yet still need cleanup.
        refreshLater(event.getPlayer());
    }

    @Override
    public void onChangeClaim(Player player, Location from, Location to, Claim claimFrom, Claim claimTo,
                              Flag flagFrom, Flag flagTo) {
        refreshLater(player);
    }

    private void refreshLater(Player player) {
        moving.add(player.getUniqueId());
        schedule();
    }

    @Override
    public void onFlagSet(Claim claim, String params) {
        claimChanged(claim);
    }

    @Override
    public void onFlagUnset(Claim claim) {
        claimChanged(claim);
    }

    private void claimChanged(Claim claim) {
        if (claim == null) refreshAll = true; // Removing a default flag.
        else edited.add(claim.getID());
        schedule();
    }

    @Override
    public void updateSettings(WorldSettingsManager settingsManager) {
        super.updateSettings(settingsManager);
        // A reload can omit a previously active flag without an unset callback.
        if (!active.isEmpty()) claimChanged(null);
    }

    private void schedule() {
        // The enclosing move or teleport can still be redirected or canceled.
        // Bulk edits and defaults can also trigger many callbacks in one tick.
        if (scheduled) return;
        scheduled = true;
        Bukkit.getScheduler().runTaskLater(plugin, () -> refresh(), 1L);
    }

    private void refresh() {
        try {
            if (refreshAll || !edited.isEmpty()) {
                for (Player player : Bukkit.getOnlinePlayers()) refresh(player);
            } else {
                for (UUID id : moving) {
                    Player player = Bukkit.getPlayer(id);
                    if (player != null) refresh(player);
                }
            }
        } finally {
            moving.clear();
            edited.clear();
            refreshAll = scheduled = false;
        }
    }

    private void refresh(Player player) {
        if (!player.isOnline()) return;
        UUID id = player.getUniqueId();
        Location location = Util.getInBoundsLocation(player);
        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(location, false, null);
        if (!refreshAll && !moving.contains(id) && !changed(claim) && !changed(claim == null ? null : claim.parent)) return;

        Flag desired = getEffectiveFlag(claim, location);
        if (desired == null) {
            release(player);
        } else if (!matches(player, desired)) {
            OverrideState before = active.get(id);
            Consumer<Player> restore = before != null && matches(player, before.applied)
                    ? before.restore : capture(player);
            apply(player, desired);
            active.put(id, new OverrideState(desired, restore));
        }
    }

    private boolean changed(Claim claim) {
        return claim != null && edited.contains(claim.getID());
    }

    private void release(Player player) {
        OverrideState state = active.remove(player.getUniqueId());
        if (state != null && matches(player, state.applied)) state.restore.accept(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        moving.remove(event.getPlayer().getUniqueId());
        release(event.getPlayer());
    }

    public void shutdown() {
        for (UUID id : new HashSet<>(active.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) release(player);
        }
        active.clear();
        moving.clear();
        edited.clear();
        refreshAll = false;
    }
}
