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
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashSet;
import java.util.UUID;
import java.util.logging.Level;

public class FlightManager implements Listener {
    // The old flag may already be gone when a change is committed. Track only
    // flight we actually switched on, never another plugin's existing grant.
    private static final HashSet<UUID> granted = new HashSet<>();
    private static final HashSet<UUID> fallImmune = new HashSet<>();
    private static long generation;

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClaimTransfer(ClaimTransferEvent event) {
        for (Player player : Util.getPlayersIn(event.getClaim())) {
            manageFlightLater(player, 1, null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrustChanged(TrustChangedEvent event) {
        String identifier = event.getIdentifier();

        // If everyone, manage flight for everyone in affected claim(s)
        if (identifier == null || identifier.equalsIgnoreCase("public") || identifier.equalsIgnoreCase("all")) {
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
        Player player = event.getPlayer();
        if (event.isConfirmed()) managePlayerFlight(player, null, player.getLocation());
        else manageFlightLater(player, 1, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onGameModeChange(PlayerGameModeChangeEvent event) {
        // Bukkit applies the new flight abilities after firing this event.
        manageFlightLater(event.getPlayer(), 1, null);
    }

    @EventHandler
    void onRespawn(PlayerRespawnEvent event) {
        fallImmune.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    void onWorldChange(PlayerChangedWorldEvent event) {
        fallImmune.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    void onFall(EntityDamageEvent event) {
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
        generation++;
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
        // A safe landing (including water) never emits a fall damage event.
        fallImmune.removeIf(id -> {
            Player player = Bukkit.getPlayer(id);
            return player == null || !player.isOnline() || player.isOnGround() || player.isInWater()
                    || player.isFlying() || player.isGliding();
        });
        if (granted.isEmpty()) return;
        for (UUID id : new HashSet<>(granted)) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline() || !player.getAllowFlight()) {
                granted.remove(id);
                continue;
            }
            try {
                managePlayerFlight(player, null, player.getLocation());
            } catch (RuntimeException error) {
                Bukkit.getLogger().log(Level.WARNING, "Could not refresh flight for " + id, error);
            }
        }
    }

    /**
     * Recheck the actual destination after Bukkit finishes movement or a
     * claim edit. A later listener can still redirect or cancel a teleport.
     * @param oldLocation retained for compatibility with existing callers
     */
    public static void manageFlightLater(@NotNull Player player, int ticks, @Nullable Location oldLocation) {
        GPFlags plugin = GPFlags.getInstance();
        if (plugin == null || !plugin.isEnabled()) return;
        long scheduled = generation;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (scheduled != generation || !player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != player) return;
            managePlayerFlight(player, null, player.getLocation());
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
        player.setFlying(false);
        player.setAllowFlight(false);
        considerForFallImmunity(player);
        MessagingUtil.sendMessage(player, TextMode.Err, Messages.CantFlyHere);
    }

    public static void considerForFallImmunity(Player player) {
        if (player.isOnGround() || player.isInWater()) return;
        Location location = player.getLocation();
        // Only the first four blocks matter. A player may be far above the build limit.
        Block start = Util.getInBoundsLocation(location).getBlock();
        Block floor = getFloor(start, Math.max(Util.getMinHeight(location), location.getBlockY() - 4));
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
        int max = Util.getMaxHeight(block.getWorld());
        if (block.getY() >= max) block = block.getWorld().getBlockAt(block.getX(), max - 1, block.getZ());
        return getFloor(block, Util.getMinHeight(block.getWorld()));
    }

    private static Block getFloor(Block block, int minY) {
        while (block.getY() > minY) {
            Material material = block.getType();
            if (material.isSolid() || material == Material.WATER) break;
            block = block.getRelative(BlockFace.DOWN);
        }
        return block;
    }

    private static void turnOnFlight(Player player) {
        if (player.getAllowFlight()) return;
        player.setAllowFlight(true);
        granted.add(player.getUniqueId());
        fallImmune.remove(player.getUniqueId());
        if (!player.isGliding()) {
            Location location = player.getLocation();
            int y = location.getBlockY();
            if (y > Util.getMaxHeight(location.getWorld()) || (y > Util.getMinHeight(location)
                    && location.clone().subtract(0, 1, 0).getBlock().getType().isAir())) {
                player.setFlying(true);
            }
        }
        MessagingUtil.sendMessage(player, TextMode.Success, Messages.EnterFlightEnabled);
    }

    private static boolean gpfManagesFlight(Player player) {
        if (player.hasPermission("gpflags.bypass.fly")) return false;
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE) return false;
        if (mode == GameMode.SPECTATOR) return false;
        return true;
    }
}
