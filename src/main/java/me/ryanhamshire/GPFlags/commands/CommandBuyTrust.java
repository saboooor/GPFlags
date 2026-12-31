package me.ryanhamshire.GPFlags.commands;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public abstract class CommandBuyTrust implements CommandExecutor {
    private final TrustOffer offer;

    protected CommandBuyTrust(TrustOffer offer) {
        this.offer = offer;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player)) {
            MessagingUtil.sendMessage(sender, TextMode.Err, Messages.PlayerOnlyCommand, command.toString());
            return true;
        }
        MessageSpecifier result = TrustPurchase.buy(GPFlags.getInstance(), GriefPrevention.instance.dataStore,
                offer, (Player) sender);
        String color = result.getMessageID() == Messages.BoughtTrust ? TextMode.Info : TextMode.Err;
        MessagingUtil.sendMessage(sender, color, result.getMessageID(), result.getMessageParams());
        return true;
    }
}
