package br.lojaplus;

import org.bukkit.OfflinePlayer;

/**
 * Dinheiro usado no mercado. O resto do plugin so conhece esta interface, por isso
 * funciona tanto com o dinheiro proprio (Bank) quanto com o de outro plugin (VaultCurrency).
 * withdraw e deposit lancam RuntimeException quando a operacao nao acontece.
 */
interface Currency {
    /** Nome usado em limite-diario e alerta-venda, como VAULT. */
    String key();

    double balance(OfflinePlayer player);

    /** reason aparece no extrato do jogador, quando a moeda tem um. */
    void withdraw(OfflinePlayer player, double amount, String reason);

    void deposit(OfflinePlayer player, double amount, String reason);

    String format(double amount);

    boolean isDecimal();
}
