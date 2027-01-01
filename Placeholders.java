package br.lojaplus;

import java.util.Locale;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

/**
 * Textos para placar, tab, chat e hologramas, como %lojaplus_saldo%.
 * So e carregada quando o PlaceholderAPI esta ligado.
 */
final class Placeholders extends PlaceholderExpansion {
    private final LojaPlus plugin;

    Placeholders(LojaPlus plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "lojaplus";
    }

    @Override
    public String getAuthor() {
        return "LojaPlus";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    /** Continua registrado depois de /papi reload. */
    @Override
    public boolean persist() {
        return true;
    }

    /** null = nome desconhecido; o PlaceholderAPI deixa o texto como estava. */
    @Override
    public String onRequest(OfflinePlayer player, String params) {
        Currency economy = plugin.economy();
        // nem todo plugin de dinheiro aceita quem esta offline
        if (player == null || economy == null || (!plugin.ownMoney() && !player.isOnline())) {
            return "";
        }
        double saved = plugin.ownMoney() ? plugin.bank().saved(player) : 0.0;
        switch (params.toLowerCase(Locale.ROOT)) {
            case "saldo":
                return economy.format(economy.balance(player));
            case "saldo_numero":
                return number(economy.balance(player));
            case "poupanca":
                return economy.format(saved);
            case "poupanca_numero":
                return number(saved);
            case "total":
                return economy.format(economy.balance(player) + saved);
            case "total_numero":
                return number(economy.balance(player) + saved);
            default:
                return null;
        }
    }

    /** Sem nome da moeda e com ponto, para plugins que fazem contas com o valor. */
    private static String number(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
