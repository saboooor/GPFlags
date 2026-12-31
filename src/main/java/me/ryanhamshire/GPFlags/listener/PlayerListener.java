package me.ryanhamshire.GPFlags.listener;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;

import me.ryanhamshire.GPFlags.FlightManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.event.PlayerPostClaimBorderEvent;
import me.ryanhamshire.GPFlags.event.PlayerPreClaimBorderEvent;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.events.ClaimDeletedEvent;

public class PlayerListener implements Listener {
    private static final class Departure {
        final Player player;
        final Claim claim;
        final Location location;

        Departure(Player player, Claim claim, Location location) {
            this.player = player;
            this.claim = claim;
            this.location = location == null ? null : location.clone();
        }
    }

    private final Map<UUID, Departure> pending = new HashMap<>();
    private boolean stopped;

    // Bukkit can still cancel or redirect a move after the synchronous access checks.
    // Several moves in the same tick share the first origin and the final destination.
    void checkArrival(Player player, Claim fromClaim, Location from) {
        if (stopped) return;
        UUID id = player.getUniqueId();
        Departure before = pending.get(id);
        if (before != null && before.player == player && from != null) return;
        Departure departure = new Departure(player, fromClaim, from);
        pending.put(id, departure);
        Bukkit.getScheduler().runTaskLater(GPFlags.getInstance(), () -> {
            if (!pending.remove(id, departure) || !player.isOnline() || Bukkit.getPlayer(id) != player) return;
            Location to = Util.getInBoundsLocation(player);
            Claim claim = GriefPrevention.instance.dataStore.getClaimAt(to, false, null);
            if (departure.location != null && departure.location.getWorld() == to.getWorld()
                    && departure.claim == claim) return;
            Bukkit.getPluginManager().callEvent(PlayerPostClaimBorderEvent.arrived(
                    player, departure.claim, claim, departure.location, to));
        }, 1L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Departure departure = pending.get(player.getUniqueId());
        if (departure != null && departure.player == player) pending.remove(player.getUniqueId());
    }

    public void shutdown() {
        stopped = true;
        pending.clear();
    }

    // Both GriefPrevention resize events fire before the new borders are committed.
    void checkResize(World world, Claim before, Claim after) {
        for (Player player : world.getPlayers()) {
            Location location = Util.getInBoundsLocation(player);
            boolean inside = before.contains(location, false, false);
            if (inside != after.contains(location, false, false)) {
                checkArrival(player, inside ? before : after.parent, location);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    private void onMove(PlayerMoveEvent event) {
        Location locTo = event.getTo();
        Location locFrom = event.getFrom();
        Player player = event.getPlayer();

        Set<Player> group = Util.getMovementGroup(player);
        if (flagsPreventMovement(locTo, locFrom, group)) {
            event.setCancelled(true);
            if (player.isGliding()) {
                player.setGliding(false);
                FlightManager.considerForFallImmunity(player);
            }
            Entity vehicleEntity = player.getVehicle();
            if (vehicleEntity instanceof Vehicle) {
                Util.breakVehicle((Vehicle) player.getVehicle(), locFrom);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void onTeleport(PlayerTeleportEvent event) {
        Location locTo = event.getTo();
        Location locFrom = event.getFrom();
        Player player = event.getPlayer();
        Set<Player> group = Util.getMovementGroup(player);
        if (flagsPreventMovement(locTo, locFrom, group)) {
            event.setCancelled(true);
        } else if (!pending.containsKey(player.getUniqueId())) {
            // Even a short teleport within a claim may be redirected out of it.
            Location from = Util.getInBoundsLocation(locFrom);
            checkArrival(player, GriefPrevention.instance.dataStore.getClaimAt(from, false, null), from);
        }
    }

    @EventHandler(ignoreCancelled = true)
    private void onMount(EntityMountEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Player)) return;
        Player player = (Player) entity;
        Location from = player.getLocation();
        Location to = event.getMount().getLocation();
        Set<Player> group = Util.getMovementGroup(player);
        if (flagsPreventMovement(to, from, group)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    private void onEnterVehicle(VehicleEnterEvent event) {
        Entity entity = event.getEntered();
        Vehicle vehicle = event.getVehicle();
        if (!(entity instanceof Player)) return;
        Player player = ((Player) entity);
        Location from = player.getLocation();
        Location to = vehicle.getLocation();
        if (flagsPreventMovement(to, from, player)) {
            event.setCancelled(true);
        }
    }
    
    @EventHandler(ignoreCancelled = true)
    private void onExitVehicle(VehicleExitEvent event) {

        // gets the player who is exiting the vehicle
        if (!(event.getExited() instanceof Player)) return;
        Player player = (Player) event.getExited();

        // manage their flight
        FlightManager.managePlayerFlight(player, null, player.getLocation());
    }

    @EventHandler(ignoreCancelled = true)
    private void onEnterBed(PlayerBedEnterEvent event) {
        Player player = event.getPlayer();
        Location from = player.getLocation();
        Location to = event.getBed().getLocation();
        if (flagsPreventMovement(to, from, player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    void onLeaveBed(PlayerBedLeaveEvent event) {
        Player player = event.getPlayer();
        Location from = player.getLocation().clone();
        Bukkit.getScheduler().runTaskLater(GPFlags.getInstance(), () -> {
            if (stopped || !player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != player) return;
            Location to = player.getLocation();
            if (flagsPreventMovement(to, from, player)) {
                player.teleport(from.add(0, 1, 0));
            }
        }, 1);
    }

    @EventHandler
    private void onClaimDelete(ClaimDeletedEvent event) {
        Claim claim = event.getClaim();
        for (Player player : Util.getPlayersIn(claim)) {
            checkArrival(player, claim, Util.getInBoundsLocation(player));
        }
    }

    @EventHandler
    void onLogin(PlayerJoinEvent event) {
        checkArrival(event.getPlayer(), null, null);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onRespawn(PlayerRespawnEvent event) {
        checkArrival(event.getPlayer(), null, null);
    }

    public static boolean flagsPreventMovement(Location to, Location from, Player player) {
        return flagsPreventMovement(to, from, Set.of(player));
    }

    /**
     * Takes in a movement and calls PreClaimBorderEvent if needed.
     * If allowed, confirm the actual border crossing on the next tick.
     * @param locTo
     * @param locFrom
     * @param players
     * @return If the movement was prevented
     */
    public static boolean flagsPreventMovement(Location locTo, Location locFrom, Set<Player> players) {
        if (locTo.getWorld() == locFrom.getWorld() &&
                locTo.getBlockX() == locFrom.getBlockX() &&
                locTo.getBlockY() == locFrom.getBlockY() &&
                locTo.getBlockZ() == locFrom.getBlockZ()) {
            return false;
        }

        if (players.isEmpty()) return false;
        Location locFromAdj = Util.getInBoundsLocation(locFrom);
        Location locToAdj = Util.getInBoundsLocation(locTo);
        DataStore dataStore = GriefPrevention.instance.dataStore;
        Claim claimFrom = dataStore.getClaimAt(locFromAdj, false, null);
        Claim claimTo = dataStore.getClaimAt(locToAdj, false, null);
        if (claimTo == claimFrom) {
            // If both claims exist and are the same, there's no context change
            if (claimTo != null) {
                return false;
            }
            // If both claims are null and are the same world, there's no context change
            if (locFrom.getWorld() == locTo.getWorld()) {
                return false;
            }
        }

        // validate that the entire manifest is allowed to move to the location
        for (Player passenger : players) {
            PlayerPreClaimBorderEvent event = new PlayerPreClaimBorderEvent(passenger, claimFrom, claimTo, locFromAdj, locToAdj);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) return true;
        }

        PlayerListener listener = GPFlags.getInstance().getPlayerListener();
        for (Player passenger : players) {
            listener.checkArrival(passenger, claimFrom, locFromAdj);
        }
        return false;
    }
}
