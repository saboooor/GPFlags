package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;

public class FlagDef_BuySubclaim extends BuyTrustFlagDefinition {

    public FlagDef_BuySubclaim(FlagManager manager, GPFlags plugin) {
        super(manager, plugin, TrustOffer.SUBCLAIM, Messages.EnableBuySubclaim, Messages.DisableBuySubclaim);
    }
}
