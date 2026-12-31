package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

public class FlagDef_ExitCommand extends PlayerMovementFlagDefinition {

    public FlagDef_ExitCommand(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public FlagParameterType getParameterType() {
        return FlagParameterType.COMMANDS;
    }

    @Override
    public void onChangeClaim(Player player, Location lastLocation, Location to, Claim claimFrom, Claim claimTo, @Nullable Flag flagFrom, @Nullable Flag flagTo) {
        if (flagFrom == null) return;

        // moving to different claim with the same params
        if (flagTo != null && flagTo.parameters.equals(flagFrom.parameters)) return;

        if (player.hasPermission("gpflags.bypass.exitcommand")) return;

        executeFlagCommandsFromConsole(flagFrom, player, claimFrom);
    }

    public void executeFlagCommandsFromConsole(Flag flag, Player player, Claim claim) {
        ClaimCommands.dispatch(flag, player, claim, Bukkit.getServer().getConsoleSender(), "Exit command: ");
    }


    @Override
    public String getName() {
        return "ExitCommand";
    }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (parameters.isEmpty()) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.ConsoleCommandRequired));
        }

        return new SetFlagResult(true, this.getSetMessage(parameters));
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.AddedExitCommand, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.RemovedExitCommand);
    }

}
