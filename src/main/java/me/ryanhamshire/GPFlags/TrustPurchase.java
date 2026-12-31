package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.util.AtomicFiles;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.DataStore;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.stream.Stream;

/** One server-thread purchase. Vault and GriefPrevention have no shared transaction.
 * Record each external call before making it and never replay an unknown outcome. */
public final class TrustPurchase {
    private static final Set<Long> BUSY = ConcurrentHashMap.newKeySet();
    private final GPFlags plugin;
    private final FlagManager flags;
    private final DataStore claims;
    private final TrustOffer offer;
    private final Player buyer;
    private final Claim claim;
    private final long id;
    private final UUID owner;
    private final Flag sale;
    private final String price;
    private final double amount;
    private final Path receipt;
    private final YamlConfiguration record = new YamlConfiguration();

    private Economy bank;
    private boolean inherited;
    private Flag reservation;

    private TrustPurchase(GPFlags plugin, DataStore claims, TrustOffer offer, Player buyer,
                          Claim claim, Flag sale, double amount) {
        this.plugin = plugin;
        this.flags = plugin.getFlagManager();
        this.claims = claims;
        this.offer = offer;
        this.buyer = buyer;
        this.claim = claim;
        this.id = claim.getID();
        this.owner = claim.getOwnerID();
        this.sale = sale;
        this.price = sale.getParameters();
        this.amount = amount;
        this.receipt = receipt(plugin, id);
    }

    private static Path receipt(GPFlags plugin, long id) {
        return plugin.getDataFolder().toPath().resolve("trust-purchases").resolve(id + ".yml");
    }

    public static void warnPending(GPFlags plugin) {
        Path directory = plugin.getDataFolder().toPath().resolve("trust-purchases");
        if (Files.notExists(directory)) return;
        try (Stream<Path> files = Files.list(directory)) {
            long count = files.filter(file -> file.getFileName().toString().endsWith(".yml")).count();
            if (count > 0) {
                plugin.getLogger().warning("Review " + count + " unfinished trust purchase(s) in " + directory
                        + " against the economy and claim records. Affected claims remain paused.");
            }
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Cannot check trust purchase records in " + directory, error);
        }
    }

    public static MessageSpecifier buy(GPFlags plugin, DataStore claims, TrustOffer offer, Player buyer) {
        FlagManager manager = plugin.getFlagManager();
        if (!manager.canEditFlags()) return new MessageSpecifier(Messages.FlagLoadFailed);
        Claim claim = claims.getClaimAt(buyer.getLocation(), false, null);
        if (claim == null || claim.getID() == null || claim.getID() < 0) {
            return new MessageSpecifier(Messages.CannotBuyTrustHere);
        }
        long id = claim.getID();
        if (!BUSY.add(id)) return pending(id);
        try {
            if (!Files.notExists(receipt(plugin, id))) return pending(id);
            Flag sale = offer.available(manager, claim, buyer);
            if (sale == null) return new MessageSpecifier(Messages.CannotBuyTrustHere);
            if (offer.alreadyGranted(claim, buyer)) return new MessageSpecifier(Messages.AlreadyHaveTrust);
            OptionalDouble amount = TrustOffer.price(sale.getParameters());
            if (!amount.isPresent()) return new MessageSpecifier(Messages.ProblemWithFlagSetup);
            return new TrustPurchase(plugin, claims, offer, buyer, claim, sale, amount.getAsDouble()).run();
        } finally {
            BUSY.remove(id);
        }
    }

    private static MessageSpecifier pending(long id) {
        return new MessageSpecifier(Messages.PurchasePending, Long.toString(id));
    }

    private MessageSpecifier run() {
        try {
            OfflinePlayer seller = null;
            if (amount > 0) {
                bank = VaultHook.getEconomy();
                if (bank == null) return new MessageSpecifier(Messages.PurchaseFailed);
                if (!VaultHook.canPay(bank, buyer, amount)) return new MessageSpecifier(Messages.NotEnoughMoney);
                if (owner != null) seller = Bukkit.getOfflinePlayer(owner);
            }

            record.set("started", Instant.now().toString());
            record.set("buyer", buyer.getUniqueId().toString());
            record.set("owner", owner == null ? "admin" : owner.toString());
            record.set("claim", id);
            record.set("offer", offer.flag);
            record.set("price", price);
            record.set("amount", amount);
            record.set("provider", bank == null ? "free" : bank.getName());
            if (!current()) return new MessageSpecifier(Messages.PurchaseFailed);

            if (offer == TrustOffer.SUBCLAIM) {
                inherited = flags.getRawClaimFlag(claim, offer.flag) == null;
                record.set("inherited", inherited);
                stage("reserving");
                // Persist the explicit off override before any funds leave the player.
                SetFlagResult result = flags.editClaimFlag(claim, sale.getFlagDefinition(),
                        FlagManager.ClaimEdit.DISABLE, buyer);
                if (!result.isSuccess()) return finish(result.getMessage().getMessageID());
                reservation = flags.getRawClaimFlag(claim, offer.flag);
                if (reservation == null || reservation.getSet()) throw new IOException("Reservation was not saved");
            }

            if (amount > 0) {
                stage("withdrawing");
                if (!confirmed(bank.withdrawPlayer(buyer, amount))) return cancel(false);
                if (!current()) return cancel(true);
                if (owner != null) {
                    stage("paying-owner");
                    if (!confirmed(bank.depositPlayer(seller, amount))) return cancel(true);
                }
            }

            if (!current()) throw new IOException("Claim or offer changed before the trust grant");
            stage("granting-trust");
            String player = buyer.getUniqueId().toString();
            claim.setPermission(player, offer.permission);
            if (offer == TrustOffer.SUBCLAIM && !claim.hasExplicitPermission(buyer.getUniqueId(), ClaimPermission.Manage)) {
                claim.setPermission(player, ClaimPermission.Manage);
            }
            claims.saveClaim(claim);
            return finish(Messages.BoughtTrust);
        } catch (IOException | RuntimeException error) {
            plugin.getLogger().log(Level.SEVERE, "Could not complete purchase for claim " + id
                    + ". Check the provider and " + receipt + " before retrying.", error);
            return Files.notExists(receipt) ? new MessageSpecifier(Messages.PurchaseFailed) : pending(id);
        }
    }

    private boolean confirmed(EconomyResponse response) throws IOException {
        if (response == null || response.type == null) throw new IOException("Missing Vault response");
        if (response.transactionSuccess() && response.amount != amount) {
            throw new IOException("Vault reported a different amount: " + response.amount + " instead of " + amount);
        }
        return response.transactionSuccess();
    }

    private boolean sameClaim() {
        return flags.canEditFlags() && Long.valueOf(id).equals(claim.getID())
                && claims.getClaim(id) == claim && Objects.equals(owner, claim.getOwnerID());
    }

    private boolean current() {
        if (!sameClaim() || offer.alreadyGranted(claim, buyer)) return false;
        if (reservation != null) return flags.getRawClaimFlag(claim, offer.flag) == reservation && !reservation.getSet();
        return offer.available(flags, claim, buyer) == sale && price.equals(sale.getParameters());
    }

    private MessageSpecifier cancel(boolean refund) throws IOException {
        if (refund) {
            stage("refunding");
            if (!confirmed(bank.depositPlayer(buyer, amount))) throw new IOException("Vault refused refund");
        }
        if (reservation != null) {
            stage("releasing-reservation");
            if (!sameClaim() || flags.getRawClaimFlag(claim, offer.flag) != reservation || reservation.getSet()) {
                throw new IOException("Reservation changed during payment");
            }
            SetFlagResult result = inherited
                    ? flags.editClaimFlag(claim, sale.getFlagDefinition(), FlagManager.ClaimEdit.UNSET, buyer)
                    : flags.editClaimFlag(claim, sale.getFlagDefinition(), FlagManager.ClaimEdit.SET, buyer, price);
            if (!result.isSuccess()) throw new IOException("Cannot restore the subclaim offer");
        }
        return finish(refund ? Messages.PurchaseRefunded : Messages.PurchaseFailed);
    }

    private void stage(String name) throws IOException {
        record.set("stage", name);
        AtomicFiles.write(receipt, record.saveToString());
    }

    private MessageSpecifier finish(Messages message) throws IOException {
        Files.delete(receipt);
        return new MessageSpecifier(message, price);
    }
}
