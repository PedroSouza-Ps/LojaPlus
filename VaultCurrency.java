package br.lojaplus;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

/** Dinheiro do Vault (EssentialsX, CMI...). So e carregada quando o Vault esta ligado. */
final class VaultCurrency implements Currency {
    private final Economy economy;

    private VaultCurrency(Economy economy) {
        this.economy = economy;
    }

    /** null se o Vault esta instalado, mas nenhum plugin de dinheiro se registrou nele. */
    static Currency find() {
        Economy economy = Bukkit.getServicesManager().load(Economy.class);
        return economy == null ? null : new VaultCurrency(economy);
    }

    /** O dinheiro de outro plugin, mesmo que o do LojaPlus seja o principal. null se nao ha nenhum. */
    static VaultCurrency other(LojaPlus plugin) {
        for (RegisteredServiceProvider<Economy> provider : Bukkit.getServicesManager().getRegistrations(Economy.class)) {
            if (provider.getPlugin() != plugin) {
                return new VaultCurrency(provider.getProvider());
            }
        }
        return null;
    }

    String pluginName() {
        return economy.getName();
    }

    /** Saldo de todos os jogadores que tem conta nele. */
    Map<OfflinePlayer, Double> allBalances(Logger logger) {
        Map<OfflinePlayer, Double> balances = new LinkedHashMap<>();
        for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
            try {
                if (player.getName() != null && economy.hasAccount(player)) {
                    balances.put(player, economy.getBalance(player));
                }
            } catch (RuntimeException e) {
                logger.log(Level.WARNING, "Saldo nao lido: " + player.getName(), e);
            }
        }
        return balances;
    }

    @Override
    public String key() {
        return "VAULT";
    }

    @Override
    public double balance(OfflinePlayer player) {
        return economy.getBalance(player);
    }

    @Override
    public void withdraw(OfflinePlayer player, double amount, String reason) {
        check(economy.withdrawPlayer(player, amount));
    }

    @Override
    public void deposit(OfflinePlayer player, double amount, String reason) {
        check(economy.depositPlayer(player, amount));
    }

    /** O Vault nao lanca erro: avisa a falha na resposta, e ela nao pode passar despercebida. */
    private static void check(EconomyResponse response) {
        if (!response.transactionSuccess()) {
            throw new IllegalStateException("Vault recusou a operacao: " + response.errorMessage);
        }
    }

    @Override
    public String format(double amount) {
        return economy.format(amount);
    }

    @Override
    public boolean isDecimal() {
        return economy.fractionalDigits() != 0; // -1 = sem arredondamento
    }
}
