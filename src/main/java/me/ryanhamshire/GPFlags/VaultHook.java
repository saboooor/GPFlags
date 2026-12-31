package me.ryanhamshire.GPFlags;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.UUID;

public class VaultHook {

    public static void giveMoney(UUID uuid, double amount) {
        Economy econ = getEconomy();
        if (econ == null || !Double.isFinite(amount) || amount <= 0) return;
        EconomyResponse result = econ.depositPlayer(Bukkit.getOfflinePlayer(uuid), amount);
        if (result == null || !result.transactionSuccess()) {
            Bukkit.getLogger().warning("Vault did not confirm a deposit for " + uuid);
        }
    }

    public static boolean takeMoney(Player player, double amount) {
        Economy econ = getEconomy();
        if (econ == null || !Double.isFinite(amount) || amount < 0) return false;
        if (amount == 0) return true;
        if (!canPay(econ, player, amount)) return false;
        EconomyResponse result = econ.withdrawPlayer(player, amount);
        return result != null && result.transactionSuccess();
    }

    static boolean canPay(Economy provider, Player player, double amount) {
        double balance = provider.getBalance(player);
        return Double.isFinite(balance) && balance >= amount;
    }

    public static Economy getEconomy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return null;
        return rsp.getProvider();
    }
}