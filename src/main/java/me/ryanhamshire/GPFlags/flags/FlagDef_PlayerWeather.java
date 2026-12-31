package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GPFlags.SetFlagResult;
import org.bukkit.WeatherType;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public class FlagDef_PlayerWeather extends PlayerEnvironmentFlagDefinition {

    public FlagDef_PlayerWeather(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public FlagParameterType getParameterType() {
        return FlagParameterType.WEATHER;
    }

    private static WeatherType weather(Flag flag) {
        if (flag.parameters.equalsIgnoreCase("sun")) return WeatherType.CLEAR;
        if (flag.parameters.equalsIgnoreCase("rain")) return WeatherType.DOWNFALL;
        return null;
    }

    @Override
    protected boolean matches(Player player, Flag flag) {
        return player.getPlayerWeather() == weather(flag);
    }

    @Override
    protected Restoration capture(Player player) {
        WeatherType previous = player.getPlayerWeather();
        return (target, endingSession) -> {
            if (previous == null) target.resetPlayerWeather();
            else target.setPlayerWeather(previous);
            return true;
        };
    }

    @Override
    protected void apply(Player player, Flag flag) {
        setPlayerWeather(player, flag);
    }

    public void setPlayerWeather(Player player, @NotNull Flag flag) {
        WeatherType weather = weather(flag);
        if (weather != null) player.setPlayerWeather(weather);
    }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (parameters.isEmpty()) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerWeatherRequired));
        }
        if (!parameters.equalsIgnoreCase("sun") && !parameters.equalsIgnoreCase("rain")) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerWeatherRequired));
        }
        return new SetFlagResult(true, this.getSetMessage(parameters));
    }

    @Override
    public String getName() {
        return "PlayerWeather";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.PlayerWeatherSet, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.PlayerWeatherUnSet);
    }

}
