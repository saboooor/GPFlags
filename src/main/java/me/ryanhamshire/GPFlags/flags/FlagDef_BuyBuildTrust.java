package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;

public class FlagDef_BuyBuildTrust extends BuyTrustFlagDefinition {

    public FlagDef_BuyBuildTrust(FlagManager manager, GPFlags plugin) {
        super(manager, plugin, TrustOffer.BUILD, Messages.EnableBuyBuildTrust, Messages.DisableBuyBuildTrust);
    }
}
