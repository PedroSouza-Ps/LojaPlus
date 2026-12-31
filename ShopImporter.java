package br.lojaplus;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Le as pastas shops/ e sections/ do EconomyShopGUI e monta uma loja no formato do LojaPlus.
 * So le arquivos: funciona com o EconomyShopGUI desligado ou ja removido, e nao altera nada dele.
 * O que nao pode ser convertido com certeza fica de fora e vai para o relatorio.
 */
final class ShopImporter {
    /** Opcoes que mudam o item ou o preco e que sabemos converter. */
    private static final Set<String> SUPPORTED = new HashSet<>(Arrays.asList(
            "material", "buy", "sell", "stack-size", "fixed-stack-size", "name", "lore", "enchantments", "hidden"));
    /** Opcoes so de aparencia ou de limite por compra: o item e o preco continuam certos sem elas. */
    private static final Set<String> IGNORED = new HashSet<>(Arrays.asList(
            "slot", "displayname", "displaylore", "bedrock-texture", "prior-lore", "hidepricinglore", "hidedefaultlore",
            "matchmeta", "max-buy", "max-sell", "min-buy", "min-sell", "close-menu", "enchanted-variants"));

    /** Nomes antigos do Bukkit para os encantamentos, usados nas lojas padrao do EconomyShopGUI. */
    private static final Map<String, String> OLD_ENCHANTMENTS = new HashMap<>();

    static {
        String[] enchantments = {
            "water_worker", "aqua_affinity",
            "damage_arthropods", "bane_of_arthropods",
            "protection_explosions", "blast_protection",
            "damage_all", "sharpness",
            "damage_undead", "smite",
            "dig_speed", "efficiency",
            "durability", "unbreaking",
            "arrow_damage", "power",
            "arrow_fire", "flame",
            "arrow_infinite", "infinity",
            "arrow_knockback", "punch",
            "protection_fall", "feather_falling",
            "protection_fire", "fire_protection",
            "protection_projectile", "projectile_protection",
            "protection_environmental", "protection",
            "loot_bonus_blocks", "fortune",
            "loot_bonus_mobs", "looting",
            "luck", "luck_of_the_sea",
            "oxygen", "respiration",
            "sweeping", "sweeping_edge",
            "sweeping_edge", "sweeping",
        };
        for (int i = 0; i < enchantments.length; i += 2) {
            OLD_ENCHANTMENTS.put(enchantments[i], enchantments[i + 1]);
        }
    }

    final YamlConfiguration shop = new YamlConfiguration();
    final List<String> skipped = new ArrayList<>();
    int sections;
    int items;
    String currency = "VAULT";

    private final File folder;
    private final Set<String> sectionIds = new HashSet<>();

    ShopImporter(File economyShopGuiFolder) {
        this.folder = economyShopGuiFolder;
    }

    /** false se nao ha pasta shops/ para importar. */
    boolean read() {
        File shops = new File(folder, "shops");
        if (!shops.isDirectory()) {
            return false;
        }
        YamlConfiguration config = open(new File(folder, "config.yml"));
        if (config != null) {
            currency = config.getString("economy-provider", currency);
        }
        List<String> names = new ArrayList<>();
        collect(shops, "", names);
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        for (String name : names) {
            readSection(name);
        }
        return true;
    }

    private static void collect(File directory, String prefix, List<String> names) {
        File[] files = directory.listFiles();
        for (File file : files == null ? new File[0] : files) {
            if (file.isDirectory()) {
                collect(file, prefix + file.getName() + "/", names);
            } else if (file.getName().endsWith(".yml")) {
                names.add(prefix + file.getName().substring(0, file.getName().length() - ".yml".length()));
            }
        }
    }

    private YamlConfiguration open(File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(file);
            return yaml;
        } catch (IOException | InvalidConfigurationException e) {
            skipped.add(file.getName() + ": arquivo com erro (" + e.getMessage() + ")");
            return null;
        }
    }

    private void readSection(String name) {
        YamlConfiguration data = open(new File(folder, "shops/" + name + ".yml"));
        YamlConfiguration look = open(new File(folder, "sections/" + name + ".yml"));
        if (data == null || look == null) {
            skipped.add(name + ": secao sem um dos dois arquivos, shops/ e sections/");
            return;
        }
        if (!look.getBoolean("enable", true) || look.getBoolean("display-item", false)) {
            skipped.add(name + ": secao desativada ou so decorativa");
            return;
        }
        String economy = look.getString("economy", currency);
        if (!economy.equalsIgnoreCase(currency)) {
            skipped.add(name + ": secao inteira usa outra moeda (" + economy + ")");
            return;
        }
        String id = uniqueId(name);
        String path = "secoes." + id;
        Map<String, ItemStack> added = new HashMap<>();
        ConfigurationSection pages = data.getConfigurationSection("pages");
        for (String page : pages == null ? Collections.<String>emptySet() : pages.getKeys(false)) {
            ConfigurationSection list = pages.getConfigurationSection(page + ".items");
            for (String key : list == null ? Collections.<String>emptySet() : list.getKeys(false)) {
                ConfigurationSection item = list.getConfigurationSection(key);
                if (item != null) {
                    readItem(name + " > " + page + " > " + key, path + ".itens.", item, added);
                }
            }
        }
        if (added.isEmpty()) {
            return;
        }
        String icon = look.getString("item.material", "CHEST");
        shop.set(path + ".nome", plainName(look, name));
        shop.set(path + ".icone", Items.material(icon) == null ? "CHEST" : Items.material(icon).name());
        sections++;
        items += added.size();
    }

    private String uniqueId(String name) {
        String base = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        String id = base;
        for (int number = 2; !sectionIds.add(id); number++) {
            id = base + "_" + number;
        }
        return id;
    }

    /** O EconomyShopGUI aceita cores hexadecimais e MiniMessage; ficam so os codigos com &. */
    private static String plainName(YamlConfiguration look, String fallback) {
        String text = look.getString("item.displayname", look.getString("item.name", look.getString("title", fallback)));
        String clean = text.replaceAll("</?[a-zA-Z#!][^<>]{0,80}>", "").replaceAll("&#[0-9a-fA-F]{6}", "")
                .replaceAll("%[^% ]+%", "").trim();
        boolean blank = ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', clean)).trim().isEmpty();
        return blank ? fallback : clean;
    }

    private void readItem(String where, String path, ConfigurationSection data, Map<String, ItemStack> added) {
        if (data.contains("section") || data.contains("action")) {
            return; // atalho para outra secao, que e importada sozinha
        }
        String problem = null;
        for (String option : data.getKeys(false)) {
            if (!SUPPORTED.contains(option) && !IGNORED.contains(option.toLowerCase(Locale.ROOT))) {
                problem = "usa a opcao \"" + option + "\", que nao sei converter";
            }
        }
        String materialName = data.getString("material", "");
        Material material = Items.material(materialName);
        ItemStack item = null;
        if (data.getBoolean("hidden", false)) {
            problem = "item escondido";
        } else if (material == null || material == Material.AIR) {
            problem = "material desconhecido nesta versao: " + materialName;
        } else if (problem == null) {
            item = new ItemStack(material);
            problem = applyExtras(item, data);
        }
        // No EconomyShopGUI, com stack-size o preco vale para a pilha inteira; aqui e sempre por unidade.
        int stack = Math.max(1, data.getInt("stack-size", data.getInt("fixed-stack-size", 1)));
        double buy = Math.ceil(Math.max(0.0, data.getDouble("buy", 0.0)) / stack * 10000.0 - 1.0e-6) / 10000.0;
        double sell = Math.floor(Math.max(0.0, data.getDouble("sell", 0.0)) / stack * 10000.0 + 1.0e-6) / 10000.0;
        if (problem == null && buy <= 0.0 && sell <= 0.0) {
            problem = "sem preco de compra nem de venda";
        }
        if (problem == null) {
            for (ItemStack other : added.values()) {
                if (other.isSimilar(item)) {
                    problem = "repetido na mesma secao";
                }
            }
        }
        if (problem != null) {
            skipped.add(where + " (" + materialName + "): " + problem);
            return;
        }
        boolean custom = item.hasItemMeta();
        String id = material.name();
        for (int number = 1; custom && (number == 1 || added.containsKey(id)); number++) {
            id = material.name() + "_ESPECIAL_" + number;
        }
        added.put(id, item);
        shop.set(path + id + ".compra", buy);
        shop.set(path + id + ".venda", sell);
        if (custom) {
            shop.set(path + id + ".item", item);
        }
    }

    /** Aplica nome, descricao e encantamentos. Retorna o problema, ou null se deu certo. */
    private static String applyExtras(ItemStack item, ConfigurationSection data) {
        List<String> texts = new ArrayList<>(data.getStringList("lore"));
        if (data.contains("name")) {
            texts.add(data.getString("name"));
        }
        for (String text : texts) {
            if (text.contains("%") || text.contains("&#") || text.matches(".*</?[a-zA-Z#!].*>.*")) {
                return "nome ou descricao com formatacao especial";
            }
        }
        List<String> enchantments = data.getStringList("enchantments");
        if (texts.isEmpty() && enchantments.isEmpty()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        if (data.contains("name")) {
            meta.setDisplayName(color(data.getString("name")));
        }
        if (data.contains("lore")) {
            List<String> lore = new ArrayList<>();
            data.getStringList("lore").forEach(line -> lore.add(color(line)));
            meta.setLore(lore);
        }
        for (String entry : enchantments) {
            String[] parts = entry.split(":");
            String key = parts[0].trim().toLowerCase(Locale.ROOT);
            Enchantment enchantment = enchantment(key);
            boolean validLevel = parts.length == 1 || (parts.length == 2 && parts[1].trim().matches("\\d{1,3}"));
            if (enchantment == null || !validLevel) {
                return "encantamento desconhecido: " + entry;
            }
            int level = parts.length == 1 ? 1 : Integer.parseInt(parts[1].trim());
            if (meta instanceof EnchantmentStorageMeta) {
                ((EnchantmentStorageMeta) meta).addStoredEnchant(enchantment, level, true);
            } else {
                meta.addEnchant(enchantment, level, true);
            }
        }
        item.setItemMeta(meta);
        return null;
    }

    private static Enchantment enchantment(String key) {
        if (!key.matches("[a-z0-9_]+")) {
            return null;
        }
        Enchantment found = Enchantment.getByKey(NamespacedKey.minecraft(key));
        String renamed = OLD_ENCHANTMENTS.get(key);
        return found == null && renamed != null ? Enchantment.getByKey(NamespacedKey.minecraft(renamed)) : found;
    }

    private static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }
}
