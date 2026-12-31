package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.event.PlayerPostClaimBorderEvent;
import me.ryanhamshire.GPFlags.flags.*;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import me.ryanhamshire.GriefPrevention.events.ClaimTransferEvent;
import me.ryanhamshire.GriefPrevention.events.TrustChangedEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashSet;
import java.util.UUID;

public class FlightManager implements Listener {
    // The old flag may already be gone when a change is committed. Track only
    // flight we actually switched on, never another plugin's existing grant.
    private static final HashSet<UUID> granted = new HashSet<>();
    private static final HashSet<UUID> fallImmune = new HashSet<>();

    @EventHandler
    public void onClaimTransfer(ClaimTransferEvent event) {
        for (Player player : Util.getPlayersIn(event.getClaim())) {
            manageFlightLater(player, 1, null);
        }
    }

    @EventHandler
    public void onTrustChanged(TrustChangedEvent event) {
        String identifier = event.getIdentifier();

        // If everyone, manage flight for everyone in affected claim(s)
        if (identifier.equalsIgnoreCase("public") || identifier.equalsIgnoreCase("all")) {
            Collection<Claim> claims = event.getClaims();
            for (Claim claim : claims) {
                for (Player player : Util.getPlayersIn(claim)) {
                    manageFlightLater(player, 1, null);
                }
            }
            return;
        }

        // If a player, manage flight for the player
        try {
            UUID uuid = UUID.fromString(identifier);
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                manageFlightLater(player, 1, null);
            }
            return;
        } catch (IllegalArgumentException ignored) {}

        // Otherwise, it's a permission
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission(identifier)) {
                manageFlightLater(player, 1, null);
            }
        }
    }

    @EventHandler
    public void onEnterNewClaim(PlayerPostClaimBorderEvent event) {
        manageFlightLater(event.getPlayer(), 1, null);
    }

    @EventHandler
    private void onFall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player)) return;
        if (fallImmune.remove(event.getEntity().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        release(event.getPlayer());
    }

    private static void release(Player player) {
        UUID id = player.getUniqueId();
        fallImmune.remove(id);
        if (granted.remove(id) && gpfManagesFlight(player) && player.getAllowFlight()) {
            player.setFlying(false);
            player.setAllowFlight(false);
        }
    }

    static void shutdown() {
        for (UUID id : new HashSet<>(granted)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) release(player);
        }
        granted.clear();
        fallImmune.clear();
    }

    // Changes to effective permissions or inherited flags can happen without
    // a movement or trust event. Only revisit players with a live grant.
    static void refreshGrants() {
        if (granted.isEmpty()) return;
        for (UUID id : new HashSet<>(granted)) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline() || !player.getAllowFlight()) {
                granted.remove(id);
                continue;
            }
            managePlayerFlight(player, null, player.getLocation());
        }
    }

    /**
     * Recheck the actual destination after Bukkit finishes movement or a
     * claim edit. A later listener can still redirect or cancel a teleport.
     * @param oldLocation retained for compatibility with existing callers
     */
    public static void manageFlightLater(@NotNull Player player, int ticks, @Nullable Location oldLocation) {
        Bukkit.getScheduler().runTaskLater(GPFlags.getInstance(), () -> {
            if (player.isOnline()) managePlayerFlight(player, null, player.getLocation());
        }, ticks);
    }

    /**
     * Apply the current rule, releasing only GPFlags flight in unflagged land.
     * @param oldLocation retained for compatibility with existing callers
     */
    public static void managePlayerFlight(@NotNull Player player, @Nullable Location oldLocation, @NotNull Location newLocation) {
        Location location = Util.getInBoundsLocation(newLocation);
        PlayerData playerData = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(location, false, playerData.lastClaim);
        Boolean allowed = gpfAllowsFlight(player, location, claim);
        if (Boolean.TRUE.equals(allowed)) {
            turnOnFlight(player);
            return;
        }
        // Explicit NoFlight restrictions still apply to external grants.
        boolean wasGranted = granted.remove(player.getUniqueId());
        if (Boolean.FALSE.equals(allowed) || (wasGranted && gpfManagesFlight(player))) {
            turnOffFlight(player);
        }
    }

    /**
     * Checks if a flag is the reason that the player allows flight at a location
     * @param player
     * @param location
     * @param claim Claim at location. Helpful in case a claim is being deleted
     * @return
     */
    public static Boolean gpfAllowsFlight(Player player, Location location, Claim claim) {
        boolean manageFlight = gpfManagesFlight(player);
        if (manageFlight) {
            if (FlagDef_OwnerMemberFly.letPlayerFly(player, location, claim)) {
                return true;
            }
            if (FlagDef_OwnerFly.letPlayerFly(player, location, claim)) {
                return true;
            }
        }
        if (!FlagDef_NoFlight.letPlayerFly(player, location, claim)) {
            return false;
        }
        if (manageFlight) {
            if (FlagDef_PermissionFly.letPlayerFly(player, location, claim)) {
                return true;
            }
        }
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    private void onFlyToggle(PlayerToggleFlightEvent event) {
        if (!event.isFlying()) manageFlightLater(event.getPlayer(), 1, null);
    }

    private static void turnOffFlight(@NotNull Player player) {
        if (!player.getAllowFlight()) return;
        MessagingUtil.sendMessage(player, TextMode.Err, Messages.CantFlyHere);
        player.setFlying(false);
        player.setAllowFlight(false);
        considerForFallImmunity(player);
    }

    public static void considerForFallImmunity(Player player) {
        Location location = player.getLocation();
        Block floor = getFloor(location.getBlock());
        if (location.getY() - floor.getY() >= 4) {
            fallImmune.add(player.getUniqueId());
        }
    }

    /**
     * Gets the block where a player who fell from another block would land
     * @param block the starting block
     * @return The landing block
     */
    public static Block getFloor(Block block) {
        Material material = block.getType();
        if (material.isSolid()) return block;
        if (material == Material.WATER) return block;
        Location location = block.getLocation();
        if (location.getBlockY() <= Util.getMinHeight(location)) return block;
        return getFloor(block.getRelative(BlockFace.DOWN));
    }

    private static void turnOnFlight(Player player) {
        if (player.getAllowFlight()) return;
        player.setAllowFlight(true);
        granted.add(player.getUniqueId());
        fallImmune.remove(player.getUniqueId());
        MessagingUtil.sendMessage(player, TextMode.Success, Messages.EnterFlightEnabled);
        if (player.isGliding()) return;
        Material below = player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType();
        if (below == Material.AIR) {
            player.setFlying(true);
        }
    }

    private static boolean gpfManagesFlight(Player player) {
        if (player.hasPermission("gpflags.bypass.fly")) return false;
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE) return false;
        if (mode == GameMode.SPECTATOR) return false;
        return true;
    }
}
