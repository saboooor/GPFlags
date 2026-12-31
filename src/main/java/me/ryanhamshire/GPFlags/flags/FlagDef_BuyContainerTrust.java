package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;

public class FlagDef_BuyContainerTrust extends BuyTrustFlagDefinition {

    public FlagDef_BuyContainerTrust(FlagManager manager, GPFlags plugin) {
        super(manager, plugin, TrustOffer.CONTAINER, Messages.EnableBuyContainerTrust, Messages.DisableBuyContainerTrust);
    }
}
