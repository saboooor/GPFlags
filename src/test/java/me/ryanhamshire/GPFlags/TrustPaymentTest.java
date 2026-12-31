package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.flags.*;
import net.milkbowl.vault.economy.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.*;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TrustPaymentTest {
    final GPFlags plugin = mock(GPFlags.class);
    final FlagManager manager = mock(FlagManager.class);
    final Player buyer = mock(Player.class);
    final Economy bank = mock(Economy.class);

    @Test void aPositiveBalanceIsNotASuccessfulWithdrawal() {
        try (var bukkit = mockStatic(Bukkit.class);
             var vault = mockStatic(VaultHook.class, CALLS_REAL_METHODS)) {
            bukkit.when(Bukkit::getServer).thenReturn(mock(org.bukkit.Server.class, RETURNS_DEEP_STUBS));
            // Only stub the service lookup. VaultHook must inspect the provider response.
            vault.when(VaultHook::getEconomy).thenReturn(bank);
            when(bank.getBalance(buyer)).thenReturn(100.0);
            when(bank.withdrawPlayer(buyer, 12)).thenReturn(
                    new EconomyResponse(0, 100, EconomyResponse.ResponseType.FAILURE, "read only"));
            assertFalse(VaultHook.takeMoney(buyer, 12));
            verify(bank).withdrawPlayer(buyer, 12);
        }
    }

    @Test void everyTrustFlagRejectsUnpayablePricesBeforeTheyReachTheFile() {
        for (FlagDefinition def : List.of(new FlagDef_BuyAccessTrust(manager, plugin),
                new FlagDef_BuyContainerTrust(manager, plugin), new FlagDef_BuyBuildTrust(manager, plugin),
                new FlagDef_BuySubclaim(manager, plugin))) {
            for (String input : List.of("NaN", "Infinity", "-1", "1e400", "1e-400", "9007199254740993", "1d", "0x1.0p1", "oops", " ")) {
                assertFalse(def.validateParameters(input, buyer).isSuccess(), input);
            }
            for (String input : List.of("0", "3.5", "25", "0.05", "1e2")) {
                assertTrue(def.validateParameters(input, buyer).isSuccess(), input);
            }
        }
    }
}
