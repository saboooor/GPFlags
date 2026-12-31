package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

final class ClaimCommands {
    private ClaimCommands() {}

    static void dispatch(Flag flag, Player player, @Nullable Claim claim, CommandSender sender, String logPrefix) {
        String owner = claim != null && flag.parameters.contains("%owner%") ? claim.getOwnerName() : null;
        // Only separators in the configured template can start another command.
        for (String template : flag.parameters.split(";")) {
            if (!player.isOnline()) return;
            String command = template.trim();
            if (command.isEmpty()) continue;
            command = command.replace("%name%", player.getName()).replace("%uuid%", player.getUniqueId().toString());
            if (owner != null) command = command.replace("%owner%", owner);
            MessagingUtil.logFlagCommands(logPrefix + command);
            Bukkit.getServer().dispatchCommand(sender, command);
        }
    }
}
