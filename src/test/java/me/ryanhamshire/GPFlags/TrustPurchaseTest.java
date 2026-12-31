package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.flags.*;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static me.ryanhamshire.GPFlags.TrustOffer.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TrustPurchaseTest {
    @TempDir Path folder;
    final UUID buyerId = UUID.randomUUID();
    final UUID owner = UUID.randomUUID();
    final GPFlags plugin = mock(GPFlags.class);
    final DataStore claims = mock(DataStore.class);
    final Claim claim = mock(Claim.class);
    final Claim parent = mock(Claim.class);
    final World world = mock(World.class);
    final Player buyer = mock(Player.class);
    final OfflinePlayer seller = mock(OfflinePlayer.class);
    final Economy bank = mock(Economy.class);
    final EconomyResponse ok = new EconomyResponse(12, 88, EconomyResponse.ResponseType.SUCCESS, "");
    final EconomyResponse no = new EconomyResponse(0, 100, EconomyResponse.ResponseType.FAILURE, "refused");
    GriefPrevention previous;
    MockedStatic<Bukkit> bukkit;
    MockedStatic<VaultHook> vault;
    FlagManager manager;
    Path data;
    Path receipt;

    @BeforeEach void setup() {
        data = folder.resolve("flags.yml");
        receipt = folder.resolve("trust-purchases/42.yml");
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getServer).thenReturn(mock(Server.class, RETURNS_DEEP_STUBS));
        bukkit.when(Bukkit::getLogger).thenReturn(mock(Logger.class));
        bukkit.when(() -> Bukkit.getOfflinePlayer(owner)).thenReturn(seller);
        vault = mockStatic(VaultHook.class, CALLS_REAL_METHODS);
        vault.when(VaultHook::getEconomy).thenReturn(bank);
        when(bank.getName()).thenReturn("test bank");
        when(bank.getBalance(buyer)).thenReturn(100.0);
        when(bank.withdrawPlayer(buyer, 12)).thenReturn(ok);
        when(bank.depositPlayer(seller, 12)).thenReturn(ok);
        when(bank.depositPlayer(buyer, 12)).thenReturn(ok);

        previous = GriefPrevention.instance;
        GriefPrevention.instance = mock(GriefPrevention.class);
        GriefPrevention.instance.dataStore = claims;
        when(GriefPrevention.instance.claimsEnabledForWorld(world)).thenReturn(true);
        when(buyer.getUniqueId()).thenReturn(buyerId);
        when(buyer.getWorld()).thenReturn(world);
        Location location = new Location(world, 0, 64, 0);
        when(buyer.getLocation()).thenReturn(location);
        when(claims.getClaimAt(location, false, null)).thenReturn(claim);
        when(claim.getID()).thenReturn(42L);
        when(claim.getOwnerID()).thenReturn(owner);
        when(claims.getClaim(42L)).thenReturn(claim);
        when(parent.getID()).thenReturn(7L);
        when(claims.getClaim(7L)).thenReturn(parent);
        claim.parent = parent;
        manager = new FlagManager() {
            @Override public SetFlagResult editClaimFlag(Claim target, FlagDefinition def, ClaimEdit edit,
                                                         CommandSender actor, String... args) {
                return editClaimFlag(data.toFile(), target, def, edit, actor, args);
            }
        };
        when(plugin.getFlagManager()).thenReturn(manager);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(mock(Logger.class));
        manager.registerFlagDefinition(new FlagDef_BuyBuildTrust(manager, plugin));
        manager.registerFlagDefinition(new FlagDef_BuyAccessTrust(manager, plugin));
        manager.registerFlagDefinition(new FlagDef_BuyContainerTrust(manager, plugin));
        manager.registerFlagDefinition(new FlagDef_BuySubclaim(manager, plugin));
    }

    @AfterEach void done() {
        GriefPrevention.instance = previous;
        if (vault != null) vault.close();
        if (bukkit != null) bukkit.close();
    }

    void offer(long id, TrustOffer type, String amount) {
        FlagDefinition def = manager.getFlagDefinitionByName(type.flag);
        assertTrue(manager.setFlag(Long.toString(id), def, true, null, amount).isSuccess());
    }

    Messages buy(TrustOffer type) {
        return TrustPurchase.buy(plugin, claims, type, buyer).getMessageID();
    }

    void noGrant() {
        verify(claim, never()).setPermission(anyString(), any());
        verify(claims, never()).saveClaim(any());
    }

    void checkReceipt(String stage) {
        assertTrue(Files.isRegularFile(receipt));
        var saved = YamlConfiguration.loadConfiguration(receipt.toFile());
        assertEquals(stage, saved.getString("stage"));
        assertEquals(buyerId.toString(), saved.getString("buyer"));
        assertEquals(owner.toString(), saved.getString("owner"));
        assertEquals(42L, saved.getLong("claim"));
        assertEquals("test bank", saved.getString("provider"));
        assertEquals(12d, saved.getDouble("amount"));
    }

    @ParameterizedTest @EnumSource(TrustOffer.class)
    void allOffersRequireConfirmedWithdrawalAndPayoutBeforeGranting(TrustOffer type) {
        offer(42, type, "12");
        assertEquals(Messages.BoughtTrust, buy(type));
        var order = inOrder(bank, claim, claims);
        order.verify(bank).withdrawPlayer(buyer, 12);
        order.verify(bank).depositPlayer(seller, 12);
        order.verify(claim).setPermission(buyerId.toString(), type.permission);
        if (type == SUBCLAIM) order.verify(claim).setPermission(buyerId.toString(), ClaimPermission.Manage);
        order.verify(claims).saveClaim(claim);
        assertFalse(Files.exists(receipt));
        assertEquals(type != SUBCLAIM, manager.getRawClaimFlag(claim, type.flag).getSet());
        if (type == SUBCLAIM) {
            assertEquals(Messages.CannotBuyTrustHere, buy(type));
            verify(bank).withdrawPlayer(buyer, 12);
        }
    }

    @ParameterizedTest @EnumSource(TrustOffer.class)
    void refusedWithdrawalNeverPaysOrGrants(TrustOffer type) {
        offer(42, type, "12");
        when(bank.withdrawPlayer(buyer, 12)).thenReturn(no);
        assertEquals(Messages.PurchaseFailed, buy(type));
        verify(bank, never()).depositPlayer(any(OfflinePlayer.class), anyDouble());
        noGrant();
        assertFalse(Files.exists(receipt));
        assertEquals("12", manager.getRawClaimFlag(claim, type.flag).getParameters());
        assertTrue(manager.getRawClaimFlag(claim, type.flag).getSet());
    }

    @Test void rejectedPayoutRefundsOnceAndRestoresTheParentOffer() {
        offer(7, SUBCLAIM, "12");
        when(bank.depositPlayer(seller, 12)).thenReturn(no);
        assertEquals(Messages.PurchaseRefunded, buy(SUBCLAIM));
        verify(bank).depositPlayer(buyer, 12);
        noGrant();
        assertFalse(Files.exists(receipt));
        assertNull(manager.getRawClaimFlag(claim, SUBCLAIM.flag));
        assertSame(manager.getRawClaimFlag(parent, SUBCLAIM.flag), SUBCLAIM.available(manager, claim, buyer));
        assertFalse(YamlConfiguration.loadConfiguration(data.toFile()).contains("42"));
    }

    @Test void inheritedAndDisabledLocalOffersFollowTheSameRulesAsTheirMessages() {
        offer(7, BUILD, "12");
        assertEquals(Messages.CannotBuyTrustHere, buy(BUILD));
        offer(42, BUILD, "12");
        manager.getRawClaimFlag(claim, BUILD.flag).setSet(false);
        assertEquals(Messages.CannotBuyTrustHere, buy(BUILD));
        offer(7, SUBCLAIM, "12");
        manager.setFlag("42", manager.getFlagDefinitionByName(SUBCLAIM.flag), false, null);
        assertEquals(Messages.CannotBuyTrustHere, buy(SUBCLAIM));
        claim.parent = null;
        offer(42, SUBCLAIM, "12");
        assertEquals(Messages.CannotBuyTrustHere, buy(SUBCLAIM));
        verifyNoInteractions(bank);
        noGrant();
    }

    @Test void higherOrEqualTrustAndOwnersCannotBeChargedOrDowngraded() {
        for (TrustOffer type : values()) offer(42, type, "12");
        when(claim.getPermission(buyerId.toString())).thenReturn(ClaimPermission.Build);
        for (TrustOffer type : values()) assertEquals(Messages.AlreadyHaveTrust, buy(type));
        when(claim.getPermission(buyerId.toString())).thenReturn(ClaimPermission.Inventory);
        assertEquals(Messages.AlreadyHaveTrust, buy(ACCESS));
        assertEquals(Messages.AlreadyHaveTrust, buy(CONTAINER));
        when(claim.getPermission(buyerId.toString())).thenReturn(null);
        when(claim.getOwnerID()).thenReturn(buyerId);
        for (TrustOffer type : values()) assertEquals(Messages.AlreadyHaveTrust, buy(type));
        verifyNoInteractions(bank);
        noGrant();
    }

    @Test void freeSaleRequiresNoProviderOrDuplicateManagement() {
        offer(42, SUBCLAIM, "0");
        when(claim.hasExplicitPermission(buyerId, ClaimPermission.Manage)).thenReturn(true);
        assertEquals(Messages.BoughtTrust, buy(SUBCLAIM));
        verifyNoInteractions(bank);
        verify(claim).setPermission(buyerId.toString(), ClaimPermission.Build);
        verify(claim, never()).setPermission(anyString(), eq(ClaimPermission.Manage));
        assertFalse(Files.exists(receipt));
    }

    @Test void oneProviderHandlesTheWholePurchaseEvenIfServicesChange() {
        offer(42, BUILD, "12");
        Economy replacement = mock(Economy.class);
        vault.when(VaultHook::getEconomy).thenReturn(bank, replacement);
        assertEquals(Messages.BoughtTrust, buy(BUILD));
        verify(bank).depositPlayer(seller, 12);
        verifyNoInteractions(replacement);
    }

    @Test void unavailableProviderOrInsufficientBalanceLeavesNoReceipt() {
        offer(42, BUILD, "12");
        vault.when(VaultHook::getEconomy).thenReturn(null, bank, bank);
        when(bank.getBalance(buyer)).thenReturn(11.99, Double.NaN);
        assertEquals(Messages.PurchaseFailed, buy(BUILD));
        assertEquals(Messages.NotEnoughMoney, buy(BUILD));
        assertEquals(Messages.NotEnoughMoney, buy(BUILD));
        verify(bank, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        noGrant();
        assertFalse(Files.exists(receipt));
    }

    @Test void badDataOrFailedReloadCannotOpenASale() {
        offer(42, BUILD, "12");
        manager.getRawClaimFlag(claim, BUILD.flag).parameters = "Infinity";
        assertEquals(Messages.ProblemWithFlagSetup, buy(BUILD));
        assertThrows(org.bukkit.configuration.InvalidConfigurationException.class, () -> manager.load("broken: ["));
        assertEquals(Messages.FlagLoadFailed, buy(BUILD));
        verifyNoInteractions(bank);
        noGrant();
    }

    @Test void subclaimReservationFailureDoesNotCharge() throws Exception {
        offer(42, SUBCLAIM, "12");
        Files.createDirectory(data);
        assertEquals(Messages.FlagSaveFailed, buy(SUBCLAIM));
        assertFalse(Files.exists(receipt));
        verify(bank, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        assertTrue(manager.getRawClaimFlag(claim, SUBCLAIM.flag).getSet());
        noGrant();
    }

    @Test void receiptWriteFailureDoesNotCharge() throws Exception {
        offer(42, BUILD, "12");
        Files.writeString(receipt.getParent(), "blocked");
        assertNotEquals(Messages.BoughtTrust, buy(BUILD));
        verify(bank, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        noGrant();
        assertEquals("blocked", Files.readString(receipt.getParent()));
    }

    @Test void reentrantCommandsCannotDuplicateTheChargeOrBuyAnotherOffer() {
        offer(42, SUBCLAIM, "12");
        offer(42, ACCESS, "12");
        when(bank.withdrawPlayer(buyer, 12)).thenAnswer(call -> {
            checkReceipt("withdrawing");
            assertFalse(YamlConfiguration.loadConfiguration(data.toFile()).getBoolean("42.buysubclaim.value", true));
            assertEquals(Messages.PurchasePending, buy(ACCESS));
            assertEquals(Messages.PurchasePending, buy(SUBCLAIM));
            return ok;
        });
        assertEquals(Messages.BoughtTrust, buy(SUBCLAIM));
        verify(bank).withdrawPlayer(buyer, 12);
        verify(bank).depositPlayer(seller, 12);
        verify(claims).saveClaim(claim);
    }

    @Test void buyerGetsRefundWhenOwnerChangesDuringDebit() {
        offer(42, BUILD, "12");
        when(bank.withdrawPlayer(buyer, 12)).thenAnswer(call -> {
            when(claim.getOwnerID()).thenReturn(UUID.randomUUID());
            return ok;
        });
        assertEquals(Messages.PurchaseRefunded, buy(BUILD));
        verify(bank).depositPlayer(buyer, 12);
        verify(bank, never()).depositPlayer(seller, 12);
        noGrant();
    }

    @Test void changedReservationIsNeverOverwrittenDuringRefund() {
        offer(42, SUBCLAIM, "12");
        when(bank.withdrawPlayer(buyer, 12)).thenAnswer(call -> {
            offer(42, SUBCLAIM, "999");
            return ok;
        });
        assertEquals(Messages.PurchasePending, buy(SUBCLAIM));
        verify(bank).depositPlayer(buyer, 12);
        assertEquals("999", manager.getRawClaimFlag(claim, SUBCLAIM.flag).getParameters());
        checkReceipt("releasing-reservation");
        noGrant();
    }

    @Test void rejectedRefundKeepsReceiptAndCannotBeRepeated() throws Exception {
        offer(42, BUILD, "12");
        when(bank.depositPlayer(seller, 12)).thenReturn(no);
        when(bank.depositPlayer(buyer, 12)).thenReturn(no);
        assertEquals(Messages.PurchasePending, buy(BUILD));
        checkReceipt("refunding");
        String before = Files.readString(receipt);
        assertEquals(Messages.PurchasePending, buy(BUILD));
        assertEquals(before, Files.readString(receipt));
        verify(bank).withdrawPlayer(buyer, 12);
        verify(bank).depositPlayer(seller, 12);
        verify(bank).depositPlayer(buyer, 12);
        noGrant();
    }

    @Test void unknownDebitKeepsTheOriginalReceiptWithoutPayingOrRefunding() {
        offer(42, BUILD, "12");
        when(bank.withdrawPlayer(buyer, 12)).thenReturn(null);
        assertEquals(Messages.PurchasePending, buy(BUILD));
        checkReceipt("withdrawing");
        verify(bank, never()).depositPlayer(any(OfflinePlayer.class), anyDouble());
        noGrant();
    }

    @Test void interruptedPayoutSkipsRefundAndASecondAttemptShowsPendingEvenIfReserved() {
        offer(42, SUBCLAIM, "12");
        when(bank.depositPlayer(seller, 12)).thenThrow(new IllegalStateException("unknown outcome"));
        assertEquals(Messages.PurchasePending, buy(SUBCLAIM));
        checkReceipt("paying-owner");
        assertEquals(Messages.PurchasePending, buy(SUBCLAIM));
        verify(bank).withdrawPlayer(buyer, 12);
        verify(bank, never()).depositPlayer(buyer, 12);
        noGrant();
    }

    @Test void grantSaveFailureKeepsEvidenceAndNeverRepeatsThePayment() {
        offer(42, ACCESS, "12");
        doThrow(new IllegalStateException("save failed")).when(claims).saveClaim(claim);
        assertEquals(Messages.PurchasePending, buy(ACCESS));
        checkReceipt("granting-trust");
        assertEquals(Messages.PurchasePending, buy(ACCESS));
        verify(bank).withdrawPlayer(buyer, 12);
        verify(bank).depositPlayer(seller, 12);
        verify(bank, never()).depositPlayer(buyer, 12);
        verify(claims).saveClaim(claim);
    }

    @Test void existingReceiptBlocksOnlyItsOwnClaimAndStartupPreservesIt() throws Exception {
        var dir = Files.createDirectories(receipt.getParent());
        Files.writeString(dir.resolve("100.yml"), "existing: pending\n");
        Files.writeString(dir.resolve("unused.tmp"), "skip me");
        offer(42, ACCESS, "12");
        assertEquals(Messages.BoughtTrust, buy(ACCESS));
        Files.writeString(receipt, "unreadable: [\n");
        TrustPurchase.warnPending(plugin);
        verify(plugin.getLogger()).warning(contains("Review 2 unfinished"));
        assertEquals(Messages.PurchasePending, buy(ACCESS));
        verify(bank).withdrawPlayer(buyer, 12);
        assertEquals("unreadable: [\n", Files.readString(receipt));
        assertEquals("existing: pending\n", Files.readString(dir.resolve("100.yml")));
    }

    @Test void mismatchedSuccessfulAmountCannotFundAPayoutOrTrustGrant() {
        offer(42, BUILD, "12");
        when(bank.withdrawPlayer(buyer, 12)).thenReturn(
                new EconomyResponse(10, 90, EconomyResponse.ResponseType.SUCCESS, "rounded"));
        assertEquals(Messages.PurchasePending, buy(BUILD));
        checkReceipt("withdrawing");
        verify(bank, never()).depositPlayer(any(OfflinePlayer.class), anyDouble());
        noGrant();
    }

    @Test void wrongPayoutAmountDoesNotTriggerAnotherAutomaticTransfer() {
        offer(42, BUILD, "12");
        when(bank.depositPlayer(seller, 12)).thenReturn(
                new EconomyResponse(Double.NaN, 0, EconomyResponse.ResponseType.SUCCESS, "unknown"));
        assertEquals(Messages.PurchasePending, buy(BUILD));
        checkReceipt("paying-owner");
        verify(bank, never()).depositPlayer(buyer, 12);
        noGrant();
    }
}
