package br.lojaplus;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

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

    @Override
    public String key() {
        return "VAULT";
    }

    @Override
    public double balance(OfflinePlayer player) {
        return economy.getBalance(player);
    }

    @Override
    public void withdraw(OfflinePlayer player, double amount) {
        check(economy.withdrawPlayer(player, amount));
    }

    @Override
    public void deposit(OfflinePlayer player, double amount) {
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
