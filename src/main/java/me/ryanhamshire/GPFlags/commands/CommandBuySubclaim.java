package me.ryanhamshire.GPFlags.commands;

import me.ryanhamshire.GPFlags.TrustOffer;

public class CommandBuySubclaim extends CommandBuyTrust {
    public CommandBuySubclaim() {
        super(TrustOffer.SUBCLAIM);
    }
}
