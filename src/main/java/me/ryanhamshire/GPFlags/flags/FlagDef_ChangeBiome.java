package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GPFlags.util.BiomeArea;
import me.ryanhamshire.GPFlags.util.BiomeBackups;
import me.ryanhamshire.GPFlags.util.BiomeGrid;
import me.ryanhamshire.GPFlags.util.BiomeQueue;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.events.ClaimDeletedEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;

public class FlagDef_ChangeBiome extends FlagDefinition {
    private final FlagManager manager;
    private final BiomeBackups backups;
    private final BiomeQueue queue;

    public FlagDef_ChangeBiome(FlagManager manager, GPFlags plugin) {
        this(manager, plugin, new BiomeBackups(plugin), new BiomeQueue(plugin));
    }

    FlagDef_ChangeBiome(FlagManager manager, GPFlags plugin, BiomeBackups backups, BiomeQueue queue) {
        super(manager, plugin);
        this.manager = manager;
        this.backups = backups;
        this.queue = queue;
    }

    @Override
    public FlagParameterType getParameterType() {
        return FlagParameterType.BIOME;
    }

    private static NamespacedKey key(String value) {
        return NamespacedKey.fromString(value.trim().toLowerCase(Locale.ROOT).replace(" ", "_"));
    }

    static String getBiomeName(NamespacedKey key) {
        return NamespacedKey.MINECRAFT.equals(key.getNamespace()) ? key.getKey() : key.toString();
    }

    public boolean changeBiome(CommandSender sender, Claim claim, String biome) {
        SetFlagResult result = request(claim, sender, biome);
        if (!result.isSuccess()) {
            MessageSpecifier message = result.getMessage();
            MessagingUtil.sendMessage(sender, TextMode.Err, message.getMessageID(), message.getMessageParams());
        }
        return result.isSuccess();
    }

    /** A null biome requests a restore. Claim commands call this only after saving flags.yml. */
    public SetFlagResult request(Claim claim, CommandSender sender, String biome) {
        if (!manager.canEditFlags()) return failed(Messages.FlagLoadFailed);
        if (claim == null || claim.getID() == null || claim.getID() < 0) {
            return failed(Messages.UpdateGPForSubdivisionFlags);
        }
        long id = claim.getID();
        try {
            if (biome == null) {
                if (backups.hasBackup(id)) restore(id, claim.getLesserBoundaryCorner().getWorld(), sender);
                else queue.cancel(id);
                return new SetFlagResult(true, getUnSetMessage());
            }
            SetFlagResult result = validateParameters(biome, sender);
            if (!result.isSuccess()) return result;
            return change(id, claim, sender, biome);
        } catch (IOException | RuntimeException error) {
            logFailure(id, error);
            return failed(Messages.ChangeBiomeFailed);
        }
    }

    private SetFlagResult change(long id, Claim bounds, CommandSender sender, String value) throws IOException {
        NamespacedKey target = key(value);
        Location lower = bounds.getLesserBoundaryCorner(), upper = bounds.getGreaterBoundaryCorner();
        World world = lower.getWorld();
        if (world == null || !world.equals(upper.getWorld())) return failed(Messages.ChangeBiomeFailed);
        BiomeGrid grid = backups.grid(world);
        if (target == null || !grid.registered(target.toString())) return failed(Messages.InvalidBiome);
        BiomeArea area = new BiomeArea(lower.getBlockX(), upper.getBlockX(),
                Math.max(lower.getBlockY(), grid.minHeight()), grid.maxHeight() - 1,
                lower.getBlockZ(), upper.getBlockZ());
        BiomeBackups.Job job = backups.start(id, grid, area, target.toString());
        String name = getBiomeName(target);
        long total = job.total();
        queue.submit(id, job, completed -> {
            if (completed == total) {
                MessagingUtil.sendMessage(sender, "<green>", Messages.ChangeBiomeCompleted, name, Long.toString(total));
            } else if (completed % 20 == 0) {
                MessagingUtil.sendMessage(sender, "<yellow>", Messages.ChangeBiomeProgress,
                        Long.toString(completed * 100 / total), Long.toString(completed), Long.toString(total));
            }
        }, error -> MessagingUtil.sendMessage(sender, TextMode.Err, Messages.ChangeBiomeFailed));
        try {
            MessagingUtil.sendMessage(sender, "<yellow>", Messages.ChangeBiomeStarted, name, Long.toString(total));
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "Biome notification failed for claim " + id, error);
        }
        return new SetFlagResult(true, getSetMessage(value));
    }

    private void restore(long id, World world, CommandSender sender) throws IOException {
        if (world == null) throw new IOException("Claim world is unavailable");
        BiomeBackups.Job job = backups.start(id, backups.grid(world), null, null);
        queue.submit(id, job, ignored -> {}, error -> MessagingUtil.sendMessage(sender, TextMode.Err, Messages.ChangeBiomeFailed));
    }

    public void resize(Claim source, Claim bounds, String biome) {
        Long id = source.getID();
        if (id == null || id < 0) return;
        queue.cancel(id);
        if (!manager.canEditFlags()) return;
        try {
            World world = source.getLesserBoundaryCorner().getWorld();
            if (world == null || !world.equals(bounds.getLesserBoundaryCorner().getWorld())
                    || !change(id, bounds, null, biome).isSuccess()) {
                plugin.getLogger().warning("Cannot resize biome change for claim " + id);
            }
        } catch (IOException | RuntimeException error) {
            logFailure(id, error);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClaimDelete(ClaimDeletedEvent event) {
        onFlagUnset(event.getClaim());
    }

    @Override
    public void onFlagUnset(Claim claim) {
        if (claim == null || claim.getID() == null || claim.getID() < 0) return;
        queue.cancel(claim.getID());
        request(claim, null, null);
    }

    public void stop() {
        queue.stop();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        queue.cancelWorld(event.getWorld().getUID());
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        resume(event.getWorld().getUID());
    }

    public void resume(UUID loadedWorld) {
        if (!manager.canEditFlags()) return;
        List<BiomeBackups.Pending> pending;
        try {
            pending = backups.pending();
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Cannot read pending biome changes", error);
            return;
        }
        if (!pending.isEmpty()) firstTimeSetup();
        for (BiomeBackups.Pending operation : pending) {
            if (queue.contains(operation.id) || (loadedWorld != null && !loadedWorld.equals(operation.world))) continue;
            World world = Bukkit.getWorld(operation.world);
            if (world == null) continue;
            try {
                Claim claim = GriefPrevention.instance.dataStore.getClaim(operation.id);
                if (!resume(operation, world, claim)) {
                    plugin.getLogger().warning("Pending biome operation no longer matches claim " + operation.id
                            + ". Check flags.yml and biome-backups before retrying.");
                }
            } catch (IOException | RuntimeException error) {
                logFailure(operation.id, error);
            }
        }
    }

    boolean resume(BiomeBackups.Pending operation, World world, Claim claim) throws IOException {
        if (!manager.canEditFlags() || !operation.world.equals(world.getUID())) return false;
        if (claim != null && (!Long.valueOf(operation.id).equals(claim.getID())
                || !world.equals(claim.getLesserBoundaryCorner().getWorld()))) return false;
        Flag flag = claim == null ? null : manager.getRawClaimFlag(claim, getName());
        boolean active = flag != null && flag.getSet();
        if (operation.target == null) {
            if (active) return false;
            restore(operation.id, world, null);
            return true;
        }
        if (!active || !operation.target.equals(String.valueOf(key(flag.getParameters())))) return false;
        return change(operation.id, claim, null, flag.getParameters()).isSuccess();
    }

    private void logFailure(long id, Exception error) {
        plugin.getLogger().log(Level.SEVERE, "Cannot start biome operation for claim " + id + ". Backups retained.", error);
    }

    private SetFlagResult failed(Messages message) {
        return new SetFlagResult(false, new MessageSpecifier(message));
    }

    @Override
    public String getName() {
        return "ChangeBiome";
    }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (parameters.trim().isEmpty()) return failed(Messages.MessageRequired);
        NamespacedKey target = key(parameters);
        if (target == null) return failed(Messages.InvalidBiome);
        String name = getBiomeName(target);
        if (sender != null && !sender.hasPermission("gpflags.flag.changebiome." + name)) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.NoFlagPermission, "ChangeBiome." + name));
        }
        return new SetFlagResult(true, getSetMessage(parameters));
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.ChangeBiomeSet, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.ChangeBiomeUnset);
    }

    @Override
    public List<FlagType> getFlagType() {
        return Collections.singletonList(FlagType.CLAIM);
    }
}
