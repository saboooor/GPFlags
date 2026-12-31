package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.OptionalDouble;

/** Shared rules for the purchase commands and the on-entry offer messages. */
public enum TrustOffer {
    ACCESS("BuyAccessTrust", ClaimPermission.Access, Messages.AccessTrustPrice),
    CONTAINER("BuyContainerTrust", ClaimPermission.Inventory, Messages.ContainerTrustPrice),
    BUILD("BuyBuildTrust", ClaimPermission.Build, Messages.BuildTrustPrice),
    SUBCLAIM("BuySubclaim", ClaimPermission.Build, Messages.SubclaimPrice);

    public final String flag;
    public final ClaimPermission permission;
    public final Messages priceMessage;

    TrustOffer(String flag, ClaimPermission permission, Messages priceMessage) {
        this.flag = flag;
        this.permission = permission;
        this.priceMessage = priceMessage;
    }

    public static OptionalDouble price(String text) {
        if (text == null) return OptionalDouble.empty();
        try {
            BigDecimal value = new BigDecimal(text.trim());
            double amount = value.doubleValue();
            if (value.signum() < 0 || !Double.isFinite(amount) || BigDecimal.valueOf(amount).compareTo(value) != 0) {
                return OptionalDouble.empty();
            }
            return OptionalDouble.of(amount);
        } catch (NumberFormatException invalid) {
            return OptionalDouble.empty();
        }
    }

    public Flag available(FlagManager manager, Claim claim, Player buyer) {
        if (claim == null || claim.getID() == null || claim.getID() < 0 || !manager.canEditFlags()) return null;
        if (this == SUBCLAIM && claim.parent == null) return null;
        // Only BuySubclaim can sell a subdivision via an inherited parent offer.
        Flag sale = this == SUBCLAIM
                ? manager.getEffectiveFlag(flag, claim, buyer.getWorld())
                : manager.getRawClaimFlag(claim, flag);
        return sale != null && sale.getSet() ? sale : null;
    }

    public boolean alreadyGranted(Claim claim, Player buyer) {
        return buyer.getUniqueId().equals(claim.getOwnerID())
                || permission.isGrantedBy(claim.getPermission(buyer.getUniqueId().toString()));
    }
}
