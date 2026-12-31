package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.List;

public abstract class BuyTrustFlagDefinition extends PlayerMovementFlagDefinition {
    private final FlagManager manager;
    private final TrustOffer offer;
    private final Messages enable;
    private final Messages disable;

    protected BuyTrustFlagDefinition(FlagManager manager, GPFlags plugin, TrustOffer offer, Messages enable, Messages disable) {
        super(manager, plugin);
        this.manager = manager;
        this.offer = offer;
        this.enable = enable;
        this.disable = disable;
    }

    @Override public FlagParameterType getParameterType() { return FlagParameterType.NUMBER; }
    @Override public String getName() { return offer.flag; }
    @Override public MessageSpecifier getSetMessage(String value) { return new MessageSpecifier(enable, value); }
    @Override public MessageSpecifier getUnSetMessage() { return new MessageSpecifier(disable); }
    @Override public List<FlagType> getFlagType() { return Collections.singletonList(FlagType.CLAIM); }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (!TrustOffer.price(parameters).isPresent()) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.CostRequired));
        }
        return new SetFlagResult(true, getSetMessage(parameters));
    }

    @Override
    public void onChangeClaim(Player player, Location from, Location to, Claim claimFrom, Claim claimTo,
                              Flag flagFrom, Flag flagTo) {
        if (flagTo == null || offer.available(manager, claimTo, player) != flagTo
                || offer.alreadyGranted(claimTo, player)) return;
        MessagingUtil.sendMessage(player, TextMode.Info, offer.priceMessage, flagTo.getParameters());
    }
}
