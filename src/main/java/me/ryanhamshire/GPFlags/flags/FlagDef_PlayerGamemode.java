package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.events.TrustChangedEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;

import java.util.Locale;

public class FlagDef_PlayerGamemode extends PlayerEnvironmentFlagDefinition {

    public FlagDef_PlayerGamemode(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public FlagParameterType getParameterType() {
        return FlagParameterType.GAME_MODE;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrustChanged(TrustChangedEvent event) {
        for (Claim claim : event.getClaims()) claimChanged(claim);
    }

    @Override
    protected Flag desiredFlag(Player player, Claim claim, Location location) {
        Flag flag = super.desiredFlag(player, claim, location);
        if (flag == null) return null;
        // Keep the legacy PlayerGamemode permission as well as the standard bypass prefix.
        if (Util.shouldBypass(player, claim, flag) || Util.shouldBypass(player, claim, getName())) return null;
        return flag;
    }

    @Override
    protected boolean matches(Player player, Flag flag) {
        return player.getGameMode().name().equalsIgnoreCase(flag.parameters);
    }

    @Override
    protected Restoration capture(Player player) {
        // Resolve the default when leaving, since the destination may be in another world.
        return (target, endingSession) -> {
            String mode = settingsManager.get(target.getWorld()).worldGamemodeDefault;
            changeGamemode(target, mode, !endingSession);
            return target.getGameMode().name().equalsIgnoreCase(mode);
        };
    }

    @Override
    protected void apply(Player player, Flag flag) {
        changeGamemode(player, flag.parameters, true);
    }

    public void changeGamemode(Player player, String gamemode, boolean sendMessage) {
        GameMode previous = player.getGameMode();
        GameMode requested = GameMode.valueOf(gamemode.toUpperCase(Locale.ROOT));
        if (previous == requested) return;
        player.setGameMode(requested);
        // PlayerGameModeChangeEvent can be cancelled or superseded by another plugin.
        if (player.getGameMode() != requested || !sendMessage) return;
        if ((previous == GameMode.CREATIVE || previous == GameMode.SPECTATOR)
                && requested != GameMode.CREATIVE && requested != GameMode.SPECTATOR
                && !player.isOnGround() && !player.getAllowFlight()) {
            FlightManager.considerForFallImmunity(player);
        }
        MessagingUtil.sendMessage(player, TextMode.Warn, Messages.PlayerGamemode, gamemode);
    }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (parameters.isEmpty()) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerGamemodeRequired));
        }
        if (!parameters.equalsIgnoreCase("survival") && !parameters.equalsIgnoreCase("creative") &&
                !parameters.equalsIgnoreCase("adventure") && !parameters.equalsIgnoreCase("spectator")) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerGamemodeRequired));
        }
        return new SetFlagResult(true, this.getSetMessage(parameters));
    }

    @Override
    public String getName() {
        return "PlayerGamemode";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.PlayerGamemodeSet, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.PlayerGamemodeUnSet);
    }

}
