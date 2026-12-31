package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.WorldSettingsManager;
import me.ryanhamshire.GPFlags.event.PlayerPostClaimBorderEvent;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.events.ClaimTransferEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Personal environment overrides, evaluated once the player has actually arrived. */
public abstract class PlayerEnvironmentFlagDefinition extends PlayerMovementFlagDefinition {
    /** Optional extension for changes that other plugins may veto. */
    @FunctionalInterface
    protected interface Restoration extends Consumer<Player> {
        boolean restore(Player player, boolean endingSession);

        @Override
        default void accept(Player player) {
            restore(player, false);
        }
    }

    private static class OverrideState {
        final Flag applied;
        final Restoration restore;

        OverrideState(Flag applied, Restoration restore) {
            this.applied = applied;
            this.restore = restore;
        }
    }

    private final Map<UUID, OverrideState> active = new HashMap<>();
    private final Set<UUID> moving = new HashSet<>();
    private final Set<Long> edited = new HashSet<>();
    private boolean refreshAll;
    private boolean scheduled;
    private boolean stopped;

    protected PlayerEnvironmentFlagDefinition(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    protected Flag desiredFlag(Player player, Claim claim, Location location) {
        return getEffectiveFlag(claim, location);
    }

    protected abstract boolean matches(Player player, Flag flag);
    protected abstract Consumer<Player> capture(Player player);
    protected abstract void apply(Player player, Flag flag);

    private Restoration captureRestoration(Player player) {
        Consumer<Player> previous = capture(player);
        if (previous instanceof Restoration) return (Restoration) previous;
        return (target, endingSession) -> {
            previous.accept(target);
            return true;
        };
    }

    @Override
    @EventHandler
    public void onPostMove(PlayerPostClaimBorderEvent event) {
        // A respawn can have no origin and no destination flag, yet still need cleanup.
        Player player = event.getPlayer();
        if (event.isConfirmed()) {
            moving.remove(player.getUniqueId());
            refresh(player, true, Collections.emptySet());
        } else {
            refreshLater(player);
        }
    }

    @Override
    public void onChangeClaim(Player player, Location from, Location to, Claim claimFrom, Claim claimTo,
                              Flag flagFrom, Flag flagTo) {
        refreshLater(player);
    }

    private void refreshLater(Player player) {
        if (stopped) return;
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

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClaimTransfer(ClaimTransferEvent event) {
        // Removing a disabled local override can reveal an inherited effect.
        // Ownership can also change a bypass even if all flags were kept.
        claimChanged(event.getClaim());
    }

    protected final void claimChanged(Claim claim) {
        if (stopped) return;
        // A new claim may receive its ID only after the creation event.
        if (claim == null || claim.getID() == null) refreshAll = true;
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
        if (scheduled) return;
        scheduled = true;
        Bukkit.getScheduler().runTaskLater(plugin, this::refresh, 1L);
    }

    private void refresh() {
        if (stopped) return;
        // Applying a game mode can synchronously trigger another move or claim edit.
        // Leave those callbacks queued for the next tick rather than losing them here.
        Set<UUID> arrivals = new HashSet<>(moving);
        Set<Long> changes = new HashSet<>(edited);
        boolean all = refreshAll;
        moving.clear();
        edited.clear();
        refreshAll = scheduled = false;
        if (all || !changes.isEmpty()) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                refresh(player, all || arrivals.contains(player.getUniqueId()), changes);
            }
        } else {
            for (UUID id : arrivals) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) refresh(player, true, changes);
            }
        }
    }

    private void refresh(Player player, boolean force, Set<Long> changes) {
        if (stopped || !player.isOnline()) return;
        try {
            UUID id = player.getUniqueId();
            Location location = Util.getInBoundsLocation(player);
            Claim claim = GriefPrevention.instance.dataStore.getClaimAt(location, false, null);
            if (!force && (claim == null || (!changes.contains(claim.getID())
                    && (claim.parent == null || !changes.contains(claim.parent.getID()))))) return;

            Flag desired = desiredFlag(player, claim, location);
            if (desired == null) {
                release(player, false);
            } else if (!matches(player, desired)) {
                OverrideState before = active.get(id);
                Restoration restore = before != null && matches(player, before.applied)
                        ? before.restore : captureRestoration(player);
                try {
                    apply(player, desired);
                } finally {
                    // A notification can fail after the server has accepted the change.
                    if (matches(player, desired)) {
                        if (stopped || !player.isOnline()) restore.restore(player, true);
                        else active.put(id, new OverrideState(desired, restore));
                    }
                }
            }
        } catch (RuntimeException error) {
            Bukkit.getLogger().log(Level.WARNING, "Could not refresh " + getName() + " for " + player.getUniqueId(), error);
        }
    }

    private void release(Player player, boolean endingSession) {
        UUID id = player.getUniqueId();
        OverrideState state = active.get(id);
        if (state == null) return;
        if (!matches(player, state.applied) || state.restore.restore(player, endingSession)) {
            active.remove(id, state);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        moving.remove(player.getUniqueId());
        try {
            release(player, true);
        } finally {
            active.remove(player.getUniqueId());
        }
    }

    public void shutdown() {
        stopped = true;
        for (UUID id : new HashSet<>(active.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player == null) continue;
            try {
                release(player, true);
            } catch (RuntimeException error) {
                Bukkit.getLogger().log(Level.WARNING, "Could not restore " + getName() + " for " + id, error);
            }
        }
        active.clear();
        moving.clear();
        edited.clear();
        refreshAll = scheduled = false;
    }
}
