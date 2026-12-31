package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GPFlags.SetFlagResult;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public class FlagDef_PlayerTime extends PlayerEnvironmentFlagDefinition {

    public FlagDef_PlayerTime(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public FlagParameterType getParameterType() {
        return FlagParameterType.TIME;
    }

    private static long ticks(Flag flag) {
        if (flag.parameters.equalsIgnoreCase("day")) return 0;
        if (flag.parameters.equalsIgnoreCase("noon")) return 6000;
        if (flag.parameters.equalsIgnoreCase("night")) return 12566;
        if (flag.parameters.equalsIgnoreCase("midnight")) return 18000;
        return -1;
    }

    @Override
    protected boolean matches(Player player, Flag flag) {
        return !player.isPlayerTimeRelative() && player.getPlayerTimeOffset() == ticks(flag);
    }

    @Override
    protected Restoration capture(Player player) {
        long offset = player.getPlayerTimeOffset();
        boolean relative = player.isPlayerTimeRelative();
        return (target, endingSession) -> {
            if (relative && offset == 0) target.resetPlayerTime();
            else target.setPlayerTime(offset, relative);
            return true;
        };
    }

    @Override
    protected void apply(Player player, Flag flag) {
        setPlayerTime(player, flag);
    }

    public void setPlayerTime(Player player, @NotNull Flag flag) {
        long ticks = ticks(flag);
        if (ticks >= 0) player.setPlayerTime(ticks, false);
    }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (parameters.isEmpty()) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerTimeRequired));
        }
        if (!parameters.equalsIgnoreCase("day") && !parameters.equalsIgnoreCase("noon") &&
                !parameters.equalsIgnoreCase("night") && !parameters.equalsIgnoreCase("midnight")) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerTimeRequired));
        }
        return new SetFlagResult(true, this.getSetMessage(parameters));
    }

    @Override
    public String getName() {
        return "PlayerTime";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.PlayerTimeSet, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.PlayerTimeUnSet);
    }

}
