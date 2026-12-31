package me.ryanhamshire.GPFlags;

import org.bukkit.configuration.ConfigurationSection;

public class WorldSettings {

    public boolean pvpRequiresClaimFlag = false;
    public String pvpDeniedMessage = "Player vs. player combat is restricted to designated areas.";
    public boolean pvpEnterClaimMessageEnabled = false;
    public String pvpEnterClaimMessage = "PvP is enabled in this claim, be careful";
    public boolean pvpExitClaimMessageEnabled = false;
    public String pvpExitClaimMessage = "PvP is disabled in this area, you are now safe";
    public String worldGamemodeDefault = "survival";
    public boolean noMonsterSpawnIgnoreSpawners = true;
    public boolean noMobSpawnIgnoreSpawners = true;
    public boolean clearFlagsOnTransferClaim = false;

    void read(ConfigurationSection config) {
        String mode = config.getString("Default Gamemode", worldGamemodeDefault);
        if (mode.equalsIgnoreCase("survival") || mode.equalsIgnoreCase("creative")
                || mode.equalsIgnoreCase("adventure") || mode.equalsIgnoreCase("spectator")) {
            worldGamemodeDefault = mode;
        }
        pvpRequiresClaimFlag = config.getBoolean("PvP Only In PvP-Flagged Claims", pvpRequiresClaimFlag);
        pvpDeniedMessage = config.getString("Message To Send When PvP Is Denied", pvpDeniedMessage);
        pvpEnterClaimMessageEnabled = config.getBoolean("Send Message On Enter PvP Enabled Claim", pvpEnterClaimMessageEnabled);
        pvpEnterClaimMessage = config.getString("Message", pvpEnterClaimMessage);
        pvpExitClaimMessageEnabled = config.getBoolean("Send Message On Exit PvP Enabled Claim", pvpExitClaimMessageEnabled);
        pvpExitClaimMessage = config.getString("ExitMessage", pvpExitClaimMessage);
        noMonsterSpawnIgnoreSpawners = config.getBoolean("NoMonsterSpawn Flag Ignores Spawners and Eggs", noMonsterSpawnIgnoreSpawners);
        noMobSpawnIgnoreSpawners = config.getBoolean("NoMobSpawn Flag Ignores Spawners and Eggs", noMobSpawnIgnoreSpawners);
        clearFlagsOnTransferClaim = config.getBoolean("Clear Flags On Transfer Claim",
                config.getBoolean("Reset Flags On Transfer Claim", clearFlagsOnTransferClaim));
    }

    void write(ConfigurationSection config) {
        config.set("Default Gamemode", worldGamemodeDefault);
        config.set("PvP Only In PvP-Flagged Claims", pvpRequiresClaimFlag);
        config.set("Message To Send When PvP Is Denied", pvpDeniedMessage);
        config.set("Send Message On Enter PvP Enabled Claim", pvpEnterClaimMessageEnabled);
        config.set("Message", pvpEnterClaimMessage);
        config.set("Send Message On Exit PvP Enabled Claim", pvpExitClaimMessageEnabled);
        config.set("ExitMessage", pvpExitClaimMessage);
        config.set("NoMonsterSpawn Flag Ignores Spawners and Eggs", noMonsterSpawnIgnoreSpawners);
        config.set("NoMobSpawn Flag Ignores Spawners and Eggs", noMobSpawnIgnoreSpawners);
        config.set("Clear Flags On Transfer Claim", clearFlagsOnTransferClaim);
    }
}
