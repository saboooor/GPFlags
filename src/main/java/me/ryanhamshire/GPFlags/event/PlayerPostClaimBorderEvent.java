package me.ryanhamshire.GPFlags.event;

import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Called when a player enters or exits a claim. Movement is reported once
 * the player has arrived. A claim edit can also move a boundary over a player.
 */
public class PlayerPostClaimBorderEvent extends PlayerEvent {

    private static HandlerList handlerList = new HandlerList();
    private Claim claimFrom, claimTo;
    private Location locFrom, locTo;
    private final boolean confirmed;

    public PlayerPostClaimBorderEvent(Player who, Claim claimFrom, Claim claimTo, Location from, Location to) {
        this(who, claimFrom, claimTo, from, to, false);
    }

    private PlayerPostClaimBorderEvent(Player who, Claim claimFrom, Claim claimTo, Location from, Location to, boolean confirmed) {
        super(who);
        this.confirmed = confirmed;
        this.claimFrom = claimFrom;
        this.claimTo = claimTo;
        this.locFrom = from;
        this.locTo = to;
    }

    public PlayerPostClaimBorderEvent(PlayerPreClaimBorderEvent playerPreClaimBorderEvent) {
        this(playerPreClaimBorderEvent.getPlayer(), playerPreClaimBorderEvent.getClaimFrom(),
                playerPreClaimBorderEvent.getClaimTo(), playerPreClaimBorderEvent.getLocFrom(), playerPreClaimBorderEvent.getLocTo());
    }

    public static PlayerPostClaimBorderEvent arrived(Player player, Claim claimFrom, Claim claimTo, Location from, Location to) {
        return new PlayerPostClaimBorderEvent(player, claimFrom, claimTo, from, to, true);
    }

    /** True when the destination was resolved from the player's location on the following tick. */
    public boolean isConfirmed() {
        return confirmed;
    }

    /**
     * Get the claim the player exited
     *
     * @return Claim the player exited
     */
    public @Nullable Claim getClaimFrom() {
        return claimFrom;
    }

    /**
     * Get the claim the player entered
     *
     * @return Claim the player entered
     */
    public @Nullable Claim getClaimTo() {
        return claimTo;
    }

    /**
     * Get the location the player moved from
     *
     * @return Location the player moved from
     */
    public Location getLocFrom() {
        return locFrom;
    }

    /**
     * Get the location the player moved to
     *
     * @return Location the player moved to
     */
    public Location getLocTo() {
        return locTo;
    }

    @Override
    public HandlerList getHandlers() {
        return handlerList;
    }

    public static HandlerList getHandlerList() {
        return handlerList;
    }

}
