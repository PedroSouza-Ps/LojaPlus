package br.lojaplus;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

/** Le o config.yml uma vez. Um /plojaplus reload cria um objeto novo. */
final class Settings {
    static final String BYPASS = "lojaplus.limite.ignorar";
    static final String DEFAULT_GROUP = "padrao";

    private final FileConfiguration config;
    private final ZoneId zone;
    private final boolean limitEnabled;
    /** grupo -> (moeda -> limite diario) */
    private final Map<String, Map<String, Double>> groups = new LinkedHashMap<>();
    /** moeda -> valor a partir do qual a equipe e avisada */
    private final Map<String, Double> alerts;
    /** grupo -> porcentagem */
    private final Map<String, Double> discounts;
    private final Map<String, Double> sellBonuses;

    Settings(FileConfiguration config, Logger logger) {
        this.config = config;
        this.limitEnabled = config.getBoolean("limite-diario.ativo", false);
        this.zone = readZone(config.getString("limite-diario.fuso-horario", ""), logger);
        ConfigurationSection section = config.getConfigurationSection("limite-diario.grupos");
        if (section != null) {
            for (String group : section.getKeys(false)) {
                groups.put(group, readAmounts(section.getConfigurationSection(group)));
            }
        }
        this.discounts = readAmounts(config.getConfigurationSection("loja-servidor.descontos"));
        this.sellBonuses = readAmounts(config.getConfigurationSection("loja-servidor.bonus-venda"));
        this.alerts = config.getBoolean("alerta-venda.ativo", false)
                ? readAmounts(config.getConfigurationSection("alerta-venda.valores"))
                : new LinkedHashMap<>();
    }

    private static ZoneId readZone(String id, Logger logger) {
        if (id == null || id.isEmpty()) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(id);
        } catch (DateTimeException e) {
            logger.warning("Fuso horario invalido: " + id + ". Usando o do servidor.");
            return ZoneId.systemDefault();
        }
    }

    private static Map<String, Double> readAmounts(ConfigurationSection section) {
        Map<String, Double> amounts = new LinkedHashMap<>();
        if (section != null) {
            for (String currency : section.getKeys(false)) {
                amounts.put(currency, section.getDouble(currency));
            }
        }
        return amounts;
    }

    ZoneId zone() {
        return zone;
    }

    boolean limitEnabled() {
        return limitEnabled;
    }

    Set<String> currencies() {
        Set<String> all = new LinkedHashSet<>();
        groups.values().forEach(amounts -> all.addAll(amounts.keySet()));
        return all;
    }

    /** Limite de um grupo, ou null se ele nao tem limite nessa moeda. */
    Double groupLimit(String group, String currency) {
        Map<String, Double> amounts = groups.get(group);
        return amounts == null ? null : amounts.get(currency);
    }

    /** Maior limite entre os grupos do jogador, ou null se a moeda nao tem limite para ele. */
    Double limitFor(Player player, String currency) {
        Double best = null;
        for (Map.Entry<String, Map<String, Double>> group : groups.entrySet()) {
            Double value = group.getValue().get(currency);
            if (value == null || (best != null && value <= best)) {
                continue;
            }
            if (group.getKey().equals(DEFAULT_GROUP) || player.hasPermission("lojaplus.limite." + group.getKey())) {
                best = value;
            }
        }
        return best;
    }

    /** Maior desconto entre os grupos do jogador, no maximo 99%. */
    double discountPercent(Player player) {
        return Math.min(99.0, best(player, discounts, "lojaplus.desconto."));
    }

    double sellBonusPercent(Player player) {
        return best(player, sellBonuses, "lojaplus.bonus.");
    }

    private static double best(Player player, Map<String, Double> percents, String permission) {
        double best = 0.0;
        for (Map.Entry<String, Double> entry : percents.entrySet()) {
            if (entry.getValue() > best && player.hasPermission(permission + entry.getKey())) {
                best = entry.getValue();
            }
        }
        return best;
    }

    /** null = sem alerta para esta moeda. */
    Double alertFor(String currency) {
        return alerts.get(currency);
    }

    // As leituras abaixo tambem usam o config.yml do jar quando a chave falta (config antigo).

    boolean marketEnabled() {
        return config.getBoolean("mercado.ativo");
    }

    /** auto, proprio ou vault. */
    String moneyMode() {
        return config.getString("dinheiro.modo").trim();
    }

    double startingBalance() {
        return Math.max(0.0, config.getDouble("dinheiro.saldo-inicial"));
    }

    /** Porcentagem por dia da poupanca. 0 = nao rende. */
    double interestPercent() {
        return Math.max(0.0, Math.min(100.0, config.getDouble("banco.rendimento-diario")));
    }

    /** Maximo que uma poupanca rende por dia, em dinheiro. */
    double interestMaximum() {
        return Math.max(0.0, config.getDouble("banco.rendimento-maximo"));
    }

    String currencySingular() {
        return config.getString("dinheiro.nome-singular");
    }

    String currencyPlural() {
        return config.getString("dinheiro.nome-plural");
    }

    String currencyFormat() {
        return config.getString("dinheiro.formato");
    }

    boolean currencyHasCents() {
        return config.getBoolean("dinheiro.centavos");
    }

    int maxOffers() {
        return config.getInt("mercado.max-itens-por-loja");
    }

    /** Nunca abaixo de 1 centavo, para uma configuracao errada nao permitir itens de graca. */
    double minPrice() {
        return Math.max(0.01, config.getDouble("mercado.preco-minimo"));
    }

    double maxPrice() {
        return config.getDouble("mercado.preco-maximo");
    }

    double taxPercent() {
        return Math.max(0.0, Math.min(100.0, config.getDouble("mercado.taxa-percentual")));
    }

    boolean isForbidden(Material material) {
        for (String name : config.getStringList("mercado.itens-proibidos")) {
            if (name.equalsIgnoreCase(material.name())) {
                return true;
            }
        }
        return false;
    }

    boolean bedrockForms() {
        return config.getBoolean("bedrock.formularios");
    }

    /** Vidro da moldura dos menus. */
    Material menuBorder() {
        Material border = Items.material(config.getString("loja-servidor.borda"));
        return border == null || border == Material.AIR ? Material.GRAY_STAINED_GLASS_PANE : border;
    }

    /** Comando da loja do servidor, sem a barra. */
    String serverShopCommand() {
        String command = config.getString("mercado.comando-loja-servidor").trim();
        return command.startsWith("/") ? command.substring(1) : command;
    }

    String message(String key, String... replacements) {
        // Sem valor padrao no codigo: se faltar no arquivo do servidor, vem do config.yml do jar.
        String text = config.getString("mensagens." + key);
        if (text == null) {
            return key;
        }
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace(replacements[i], replacements[i + 1]);
        }
        return color(text);
    }

    String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }
}
