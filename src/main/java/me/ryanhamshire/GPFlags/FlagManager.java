package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.util.AtomicFiles;
import me.ryanhamshire.GPFlags.flags.FlagDef_ChangeBiome;
import me.ryanhamshire.GPFlags.flags.FlagDefinition;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nullable;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Manager for flags
 * Inherited = Checks higher levels
 * Self = Doesn't check higher levels
 * Raw = Will return the flag for flags that are set to be unset
 * Logical = Will return null for flags that are set to be unset
 */
@SuppressWarnings({"WeakerAccess", "unused"})
public class FlagManager {

    private final ConcurrentHashMap<String, FlagDefinition> definitions;
    private volatile ConcurrentHashMap<String, ConcurrentHashMap<String, Flag>> flags;
    private Map<String, Object> unknownFlags = Collections.emptyMap();
    private boolean loadFailed;
    private final List<String> worlds = new ArrayList<>();

    public static final String DEFAULT_FLAG_ID = "-2";
    public static final String CLAIM_MANAGER_SET_FLAGS_FLAG = "AllowClaimManagersSetFlags";

    public FlagManager() {
        this.definitions = new ConcurrentHashMap<>();
        this.flags = new ConcurrentHashMap<>();
        Bukkit.getWorlds().forEach(world -> worlds.add(world.getName()));
    }

    /**
     * Register a new flag definition
     *
     * @param def Flag Definition to register
     */
    public void registerFlagDefinition(FlagDefinition def) {
        String name = def.getName();
        this.definitions.put(name.toLowerCase(Locale.ROOT), def);
    }

    /**
     * Get a flag definition by name
     *
     * @param name Name of the flag to get
     * @return Flag definition by name
     */
    public FlagDefinition getFlagDefinitionByName(String name) {
        return this.definitions.get(name.toLowerCase(Locale.ROOT));
    }

    /**
     * Get a collection of all registered flag definitions
     *
     * @return All registered flag definitions
     */
    public Collection<FlagDefinition> getFlagDefinitions() {
        return new ArrayList<>(this.definitions.values());
    }

    /**
     * Get a collection of names of all registered flag definitions
     *
     * @return Names of all registered flag definitions
     */
    public Collection<String> getFlagDefinitionNames() {
        return new ArrayList<>(this.definitions.keySet());
    }

    /**
     * Set a flag for a claim. This is called on startup to load the datastore and when setting a flag to a value including false
     *
     * @param claimId  ID of {@link Claim} which this flag will be attached to
     * @param def      Flag definition to set
     * @param isActive Whether the flag will be active or not
     * @param args     Message parameters
     * @return Result of setting flag
     */
    public SetFlagResult setFlag(String claimId, FlagDefinition def, boolean isActive, CommandSender sender, String... args) {
        if (!canEditFlags()) return new SetFlagResult(false, Messages.FlagLoadFailed);
        return putFlag(flags, claimId, def, isActive, sender, args);
    }

    public boolean canEditFlags() {
        return !loadFailed;
    }

    public enum ClaimEdit { SET, DISABLE, UNSET }

    /** Apply one interactive claim edit. No flag callbacks or world changes
     * are allowed until the new flag data has been saved successfully. */
    public SetFlagResult editClaimFlag(Claim claim, FlagDefinition def, ClaimEdit edit,
                                       CommandSender sender, String... args) {
        return editClaimFlag(new File(FlagsDataStore.flagsFilePath), claim, def, edit, sender, args);
    }

    SetFlagResult editClaimFlag(File file, Claim claim, FlagDefinition def, ClaimEdit edit,
                                CommandSender sender, String... args) {
        if (!canEditFlags()) return new SetFlagResult(false, Messages.FlagLoadFailed);
        if (claim == null || claim.getID() == null || claim.getID() < 0) {
            return new SetFlagResult(false, Messages.UpdateGPForSubdivisionFlags);
        }
        String id = claim.getID().toString();
        String key = def.getName().toLowerCase(Locale.ROOT);
        ConcurrentHashMap<String, Flag> existing = flags.get(id);
        Flag before = existing == null ? null : existing.get(key);
        // Unsetting an inherited flag disables it locally. Removing an explicit
        // value restores inheritance, as in unSetFlag.
        boolean remove = edit == ClaimEdit.UNSET && before != null;
        boolean enable = edit == ClaimEdit.SET;
        ConcurrentHashMap<String, ConcurrentHashMap<String, Flag>> staged = new ConcurrentHashMap<>();
        SetFlagResult result = putFlag(staged, id, def, enable, sender, args);
        if (!result.success) return result;
        Flag replacement = staged.get(id).get(key);
        ConcurrentHashMap<String, Flag> updated = existing == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(existing);
        if (remove) updated.remove(key);
        else updated.put(key, replacement);
        if (updated.isEmpty()) flags.remove(id);
        else flags.put(id, updated);

        try {
            save(file.getPath());
        } catch (IOException | RuntimeException error) {
            restoreClaim(id, existing);
            Bukkit.getLogger().log(Level.SEVERE, "Cannot save flags for claim " + id, error);
            return new SetFlagResult(false, Messages.FlagSaveFailed);
        }

        if (def instanceof FlagDef_ChangeBiome) {
            result = ((FlagDef_ChangeBiome) def).request(claim, sender, enable ? replacement.getParameters() : null);
            if (!result.success) {
                restoreClaim(id, existing);
                try {
                    save(file.getPath());
                } catch (IOException | RuntimeException error) {
                    loadFailed = true;
                    Bukkit.getLogger().log(Level.SEVERE, "Cannot roll back biome flag for claim " + id, error);
                    return new SetFlagResult(false, Messages.FlagLoadFailed);
                }
                return result;
            }
        }
        if (enable && (before == null || !before.getSet())) def.incrementInstances();
        if (!(def instanceof FlagDef_ChangeBiome)) apply(claim, replacement);
        return result;
    }

    private void restoreClaim(String id, ConcurrentHashMap<String, Flag> existing) {
        if (existing == null) flags.remove(id);
        else flags.put(id, existing);
    }

    private SetFlagResult putFlag(ConcurrentHashMap<String, ConcurrentHashMap<String, Flag>> destination,
                                  String claimId, FlagDefinition def, boolean isActive,
                                  CommandSender sender, String... args) {
        StringBuilder internalParameters = new StringBuilder();
        StringBuilder friendlyParameters = new StringBuilder();
        for (String arg : args) {
            friendlyParameters.append(arg).append(" ");
            if (def.getName().equals("NoEnterPlayer") && !arg.isEmpty()) {
                if (arg.length() <= 30) {
                    OfflinePlayer offlinePlayer;
                    try {
                        offlinePlayer = Bukkit.getOfflinePlayerIfCached(arg);
                        if (offlinePlayer != null) {
                            arg = offlinePlayer.getUniqueId().toString();
                        }
                    } catch (NoSuchMethodError ignored) {
                        offlinePlayer = Bukkit.getOfflinePlayer(arg);
                        arg = offlinePlayer.getUniqueId().toString();
                    }

                }
            }
            internalParameters.append(arg).append(" ");
        }
        internalParameters = new StringBuilder(internalParameters.toString().trim());
        friendlyParameters = new StringBuilder(friendlyParameters.toString().trim());

        SetFlagResult result;
        if (isActive) {
            result = def.validateParameters(friendlyParameters.toString(), sender);
            if (!result.success) return result;
        } else {
            result = new SetFlagResult(true, def.getUnSetMessage());
        }

        Flag flag = new Flag(def, internalParameters.toString());
        flag.setSet(isActive);
        String key = def.getName().toLowerCase(Locale.ROOT);
        Flag previous = destination.computeIfAbsent(claimId, ignored -> new ConcurrentHashMap<>()).put(key, flag);
        if (destination == flags) activate(claimId, flag, previous == null || !previous.getSet());
        return result;
    }

    private void activate(String claimId, Flag flag, boolean newlyActive) {
        FlagDefinition def = flag.getFlagDefinition();
        if (flag.getSet() && newlyActive) def.incrementInstances();

        if (DEFAULT_FLAG_ID.equals(claimId)) {
            for (Claim claim : GriefPrevention.instance.dataStore.getClaims()) apply(claim, flag);
            return;
        }

        if (GriefPrevention.instance == null || GriefPrevention.instance.dataStore == null) return;
        long id;
        try {
            id = Long.parseLong(claimId);
        } catch (NumberFormatException ignored) {
            return; // World and server flags have no matching claim.
        }
        Claim claim = GriefPrevention.instance.dataStore.getClaim(id);
        if (claim != null) apply(claim, flag);
    }

    private void apply(Claim claim, Flag flag) {
        if (flag.getSet()) flag.getFlagDefinition().onFlagSet(claim, flag.getParameters());
        else flag.getFlagDefinition().onFlagUnset(claim);
    }

    /**
     *
     * @param claim claim or subclaim
     * @param flag flag name, ignoring case
     * @return The raw instance of the flag
     */
    public @Nullable Flag getRawClaimFlag(@NotNull Claim claim, @NotNull String flag) {
        if (claim.getID() == null || claim.getID() < 0) return null;
        String claimId = claim.getID().toString();
        ConcurrentHashMap<String, Flag> claimFlags = this.flags.get(claimId);
        if (claimFlags == null) return null;
        return claimFlags.get(flag.toLowerCase(Locale.ROOT));
    }

    public @Nullable Flag getRawDefaultFlag(@NotNull String flag) {
        ConcurrentHashMap<String, Flag> defaultFlags = flags.get(DEFAULT_FLAG_ID);
        if (defaultFlags == null) return null;
        return defaultFlags.get(flag.toLowerCase(Locale.ROOT));
    }

    public @Nullable Flag getRawWorldFlag(@NotNull World world, @NotNull String flag) {
        ConcurrentHashMap<String, Flag> worldFlags = flags.get(world.getName());
        if (worldFlags == null) return null;
        return worldFlags.get(flag.toLowerCase(Locale.ROOT));
    }

    public @Nullable Flag getRawServerFlag(@NotNull String flag) {
        ConcurrentHashMap<String, Flag> serverFlags = this.flags.get("everywhere");
        if (serverFlags == null) return null;
        return serverFlags.get(flag.toLowerCase(Locale.ROOT));
    }

    /**
     * @param location
     * @param flagname
     * @param claim
     * @return the effective flag at the location
     */
    public @Nullable Flag getEffectiveFlag(@Nullable Location location, @NotNull String flagname, @Nullable Claim claim) {
        if (location == null) return null;
        flagname = flagname.toLowerCase(Locale.ROOT);
        Flag flag;
        if (GriefPrevention.instance.claimsEnabledForWorld(location.getWorld())) {
            if (claim != null) {
                flag = getRawClaimFlag(claim, flagname);
                if (flag != null) {
                    if (flag.getSet()) return flag;
                    return null;
                }
                Claim parent = claim.parent;
                if (parent != null) {
                    flag = getRawClaimFlag(parent, flagname);
                    if (flag != null) {
                        if (flag.getSet()) return flag;
                        return null;
                    }
                }
                flag = getRawDefaultFlag(flagname);
                if (flag != null) {
                    if (flag.getSet()) return flag;
                    return null;
                }
            }
        }

        flag = getRawWorldFlag(location.getWorld(), flagname);
        if (flag != null && flag.getSet()) return flag;

        flag = getRawServerFlag(flagname);
        if (flag != null && flag.getSet()) return flag;

        return null;
    }

    /**
     *
     * @param flagname
     * @param claim
     * @param world World to be checked if claim is null
     * @return
     */
    public @Nullable Flag getEffectiveFlag(@NotNull String flagname, @Nullable Claim claim, @NotNull World world) {
        flagname = flagname.toLowerCase(Locale.ROOT);
        Flag flag;
        if (claim != null && GriefPrevention.instance.claimsEnabledForWorld(world)) {
            flag = getRawClaimFlag(claim, flagname);
            if (flag != null) {
                if (flag.getSet()) return flag;
                return null;
            }
            Claim parent = claim.parent;
            if (parent != null) {
                flag = getRawClaimFlag(parent, flagname);
                if (flag != null) {
                    if (flag.getSet()) return flag;
                    return null;
                }
            }
            flag = getRawDefaultFlag(flagname);
            if (flag != null) {
                if (flag.getSet()) return flag;
                return null;
            }
        }

        flag = getRawWorldFlag(world, flagname);
        if (flag != null && flag.getSet()) return flag;

        flag = getRawServerFlag(flagname);
        if (flag != null && flag.getSet()) return flag;

        return null;
    }

    /**
     * Get all flags in a claim
     *
     * @param claim Claim to get flags from
     * @return All flags in this claim
     */
    public Collection<Flag> getFlags(Claim claim) {
        if (claim == null) return null;
        return getFlags(claim.getID().toString());
    }

    /**
     * Get all flags in a claim
     *
     * @param claimID ID of claim
     * @return All flags in this claim
     */
    public Collection<Flag> getFlags(String claimID) {
        if (claimID == null) return null;
        ConcurrentHashMap<String, Flag> claimFlags = this.flags.get(claimID);
        if (claimFlags == null) {
            return new ArrayList<>();
        } else {
            return new ArrayList<>(claimFlags.values());
        }
    }

    /**
     * Unset a flag in a claim
     *
     * @param claim Claim to remove flag from
     * @param def   Flag definition to remove
     * @return Flag result
     */
    public SetFlagResult unSetFlag(Claim claim, FlagDefinition def) {
        return unSetFlag(claim.getID().toString(), def);
    }

    /**
     * Unset a flag in a claim
     *
     * @param claimId ID of claim
     * @param def     Flag definition to remove
     * @return Flag result
     */
    public SetFlagResult unSetFlag(String claimId, FlagDefinition def) {
        if (!canEditFlags()) return new SetFlagResult(false, Messages.FlagLoadFailed);
        ConcurrentHashMap<String, Flag> claimFlags = this.flags.get(claimId);
        if (claimFlags == null || !claimFlags.containsKey(def.getName().toLowerCase(Locale.ROOT))) {
            return this.setFlag(claimId, def, false, null);
        } else {
            try {
                Claim claim = GriefPrevention.instance.dataStore.getClaim(Long.parseLong(claimId));
                def.onFlagUnset(claim);
            } catch (Throwable ignored) {}
            claimFlags.remove(def.getName().toLowerCase(Locale.ROOT));
            return new SetFlagResult(true, def.getUnSetMessage());
        }
    }

    List<MessageSpecifier> load(String input) throws InvalidConfigurationException {
        // A failed reload must leave the old flags active and the source file
        // available for repair. Delay all callbacks until validation succeeds.
        loadFailed = true;
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(input);
        if (yaml.getKeys(false).isEmpty() && (!flags.isEmpty() || !unknownFlags.isEmpty())
                && input.replaceAll("(?m)#.*$", "").trim().isEmpty()) {
            throw new InvalidConfigurationException("Missing or empty flags file. Use {} for an intentional reset.");
        }
        ConcurrentHashMap<String, ConcurrentHashMap<String, Flag>> next = new ConcurrentHashMap<>();
        Map<String, Object> unavailable = new LinkedHashMap<>();
        List<MessageSpecifier> errors = new ArrayList<>();
        for (String claimID : yaml.getKeys(false)) {
            if (!yaml.isConfigurationSection(claimID)) {
                throw new InvalidConfigurationException("Expected flags for " + claimID);
            }
            Set<String> seen = new HashSet<>();
            for (String flagName : yaml.getConfigurationSection(claimID).getKeys(false)) {
                String path = claimID + "." + flagName;
                FlagDefinition def = getFlagDefinitionByName(flagName);
                if (def == null) {
                    // Optional integrations may be missing at startup.
                    unavailable.put(path, yaml.isConfigurationSection(path)
                            ? yaml.getConfigurationSection(path).getValues(false) : yaml.get(path));
                    continue;
                }

                if (!seen.add(def.getName().toLowerCase(Locale.ROOT))) {
                    throw new InvalidConfigurationException("Duplicate flag for " + path);
                }
                if (yaml.isConfigurationSection(path)) {
                    Set<String> keys = yaml.getConfigurationSection(path).getKeys(false);
                    if (keys.isEmpty() || !Set.of("params", "value").containsAll(keys)) {
                        throw new InvalidConfigurationException("Unexpected flag fields for " + path);
                    }
                }
                String value = path + ".value";
                String parameters = yaml.isConfigurationSection(path) ? path + ".params" : path;
                if ((yaml.contains(value) && !yaml.isBoolean(value)) || yaml.isList(parameters)
                        || yaml.isConfigurationSection(parameters)) {
                    throw new InvalidConfigurationException("Invalid flag data for " + path);
                }
                String params = yaml.getString(parameters, "");
                if (FlagsDataStore.PRIOR_CONFIG_VERSION == 0) params = MessagingUtil.reserialize(params);
                SetFlagResult result = putFlag(next, claimID, def, yaml.getBoolean(value, true), null, params);
                if (!result.success) errors.add(result.message);
            }
        }
        if (!errors.isEmpty()) return errors;

        ConcurrentHashMap<String, ConcurrentHashMap<String, Flag>> previous = flags;
        flags = next;
        unknownFlags = unavailable;
        loadFailed = false;
        next.forEach((id, values) -> values.forEach((key, flag) -> {
            Map<String, Flag> old = previous.get(id);
            Flag before = old == null ? null : old.get(key);
            activate(id, flag, before == null || !before.getSet());
        }));
        return errors;
    }

    public void save() {
        try {
            this.save(FlagsDataStore.flagsFilePath);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public HashSet<String> getUsedFlags() {
        HashSet<String> usedFlags = new HashSet<>();
        Set<String> claimIDs = this.flags.keySet();
        for (String claimID : claimIDs) {
            ConcurrentHashMap<String, Flag> claimFlags = this.flags.get(claimID);
            usedFlags.addAll(claimFlags.keySet());
        }
        return usedFlags;
    }

    public String flagsToString() {
        YamlConfiguration yaml = new YamlConfiguration();
        unknownFlags.forEach(yaml::set);

        Set<String> claimIDs = this.flags.keySet();
        for (String claimID : claimIDs) {
            ConcurrentHashMap<String, Flag> claimFlags = this.flags.get(claimID);
            Set<String> flagNames = claimFlags.keySet();
            for (String flagName : flagNames) {
                Flag flag = claimFlags.get(flagName);
                String paramsPath = claimID + "." + flagName + ".params";
                yaml.set(paramsPath, flag.parameters);
                String valuePath = claimID + "." + flagName + ".value";
                yaml.set(valuePath, flag.getSet());
            }
        }

        return yaml.saveToString();
    }

    public void save(String filepath) throws IOException {
        if (!canEditFlags()) throw new IOException("Refusing to overwrite flags after a failed reload");
        AtomicFiles.write(new File(filepath).toPath(), flagsToString());
    }

    /**
     *
     * @param file
     * @return A list of errors
     * @throws IOException
     * @throws InvalidConfigurationException
     */
    public List<MessageSpecifier> load(File file) throws IOException, InvalidConfigurationException {
        loadFailed = true;
        return load(AtomicFiles.read(file.toPath()));
    }

    /** Clear only this claim's local flags on an opted-in ownership transfer.
     * Defer world cleanup until the replacement file is safely in place. */
    public void clearTransferredClaim(Claim claim) throws IOException {
        clearTransferredClaim(claim, new File(FlagsDataStore.flagsFilePath));
    }

    void clearTransferredClaim(Claim claim, File destination) throws IOException {
        if (!canEditFlags()) throw new IOException("Cannot change flags during a failed reload");
        if (claim.getID() == null || claim.getID() < 0) return;
        String id = claim.getID().toString();
        ConcurrentHashMap<String, Flag> removed = flags.remove(id);
        Map<String, Object> original = unknownFlags;
        Map<String, Object> remaining = new LinkedHashMap<>(original);
        boolean changed = remaining.keySet().removeIf(key -> key.startsWith(id + "."));
        if (!changed && (removed == null || removed.isEmpty())) return;
        unknownFlags = remaining;
        try {
            save(destination.getPath());
        } catch (IOException | RuntimeException error) {
            unknownFlags = original;
            if (removed != null) flags.put(id, removed);
            throw error;
        }
        if (removed != null) {
            for (Flag flag : removed.values()) {
                if (flag.getSet()) flag.getFlagDefinition().onFlagUnset(claim);
            }
        }
    }

    public void clear() {
        this.flags.clear();
        unknownFlags = Collections.emptyMap();
    }

    void removeExceptClaimIDs(HashSet<String> validClaimIDs) {
        HashSet<String> toRemove = new HashSet<>();
        for (String key : this.flags.keySet()) {
            //if not a valid claim ID (maybe that claim was deleted)
            if (!validClaimIDs.contains(key)) {
                try {
                    long numericalValue = Long.parseLong(key);

                    //if not a special value like default claims ID, remove
                    if (numericalValue >= 0) toRemove.add(key);
                } catch (NumberFormatException ignore) {
                } //non-numbers represent server or world flags, so ignore those
            }
        }
        for (String key : toRemove) {
            this.flags.remove(key);
        }
        if (!toRemove.isEmpty() || FlagsDataStore.PRIOR_CONFIG_VERSION == 0) save();
    }

}
