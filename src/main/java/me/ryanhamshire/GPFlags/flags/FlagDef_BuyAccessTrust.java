package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;

public class FlagDef_BuyAccessTrust extends BuyTrustFlagDefinition {

    public FlagDef_BuyAccessTrust(FlagManager manager, GPFlags plugin) {
        super(manager, plugin, TrustOffer.ACCESS, Messages.EnableBuyAccessTrust, Messages.DisableBuyAccessTrust);
    }
}
