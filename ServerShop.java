package br.lojaplus;

import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Loja do servidor propria do LojaPlus: le loja-servidor.yml, vende e compra itens dos jogadores. */
final class ServerShop {
    private static final String FILE = "loja-servidor.yml";
    /** SHA-256 do loja-servidor.yml que veio nas versoes 2.0-2.1 e 2.2-3.1. */
    private static final List<String> OLD_CATALOGS = Arrays.asList(
            "01b44288e5600521ec5acedc3cc87c93fd8fee32461dfb68c003cf30e96bdc11",
            "d7b2b0cedba8e45187470a2847b134640dd8481b03d481d844515004c4dc70c9");
    private static final double ROUNDING = 1.0e-6;

    static final class Section {
        final String id;
        final String name;
        final ItemStack icon;
        /** Vidro da moldura; null = o do config.yml. */
        final Material border;
        /** Desativada: some da loja, mas continua no arquivo. */
        final boolean active;
        /** Inclui os desativados, para a equipe poder edita-los. */
        final Map<String, Product> products = new LinkedHashMap<>();

        Section(String id, String name, ItemStack icon, Material border, boolean active) {
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.border = border;
            this.active = active;
        }

        List<Product> activeProducts() {
            List<Product> result = new ArrayList<>(products.values());
            result.removeIf(product -> !product.active);
            return result;
        }
    }

    static final class Product {
        final String sectionId;
        final String id;
        final ItemStack item;
        /** 0 = nao vendemos ao jogador. */
        final double buyPrice;
        /** 0 = nao compramos do jogador. */
        final double sellPrice;
        /** false quando o item ou a secao dele foi desativado: ninguem compra nem vende. */
        final boolean active;
        /** Menor preco de compra deste mesmo item em toda a loja; infinito se nao esta a venda. */
        double cheapestBuy = Double.POSITIVE_INFINITY;

        Product(String sectionId, String id, ItemStack item, double buyPrice, double sellPrice, boolean active) {
            this.sectionId = sectionId;
            this.id = id;
            this.item = item;
            this.buyPrice = buyPrice;
            this.sellPrice = sellPrice;
            this.active = active;
        }
    }

    /** Quanto de um produto o jogador tem e quanto vale (sem arredondar). */
    static final class SaleLine {
        final Product product;
        final int amount;
        final double value;

        SaleLine(Product product, int amount, double value) {
            this.product = product;
            this.amount = amount;
            this.value = value;
        }
    }

    private final LojaPlus plugin;
    private final File file;
    private Map<String, Section> sections = new LinkedHashMap<>();
    /** Mesmos produtos, por material, para achar rapido em lojas com centenas de itens. */
    private Map<Material, List<Product>> byMaterial = new HashMap<>();

    ServerShop(LojaPlus plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), FILE);
    }

    // ---------------------------------------------------------------- leitura

    /** Se o arquivo tiver erro, mantem a loja que ja estava carregada. */
    boolean load() {
        if (!file.exists()) {
            plugin.saveResource(FILE, false);
        } else if (isUntouchedOldCatalog() && backup() != null) {
            plugin.getLogger().info("Catalogo antigo da loja, sem nenhuma edicao: trocado pelo novo. Copia em backups/.");
            plugin.saveResource(FILE, true);
        }
        try {
            apply(read(open()));
            return true;
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "Erro em " + FILE + "; a loja do servidor nao foi atualizada.", e);
            return false;
        }
    }

    /** true so se o arquivo for identico ao de uma versao anterior. Loja editada nunca e trocada sozinha. */
    private boolean isUntouchedOldCatalog() {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()));
            return OLD_CATALOGS.contains(String.format("%064x", new BigInteger(1, hash)));
        } catch (IOException | NoSuchAlgorithmException e) {
            plugin.getLogger().log(Level.WARNING, "Nao foi possivel conferir a versao de " + FILE, e);
            return false;
        }
    }

    private YamlConfiguration open() throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file);
        return yaml;
    }

    private void apply(Map<String, Section> loaded) {
        sections = loaded;
        byMaterial = index(loaded);
    }

    private static Map<Material, List<Product>> index(Map<String, Section> loaded) {
        Map<Material, List<Product>> index = new HashMap<>();
        for (Section section : loaded.values()) {
            for (Product product : section.activeProducts()) {
                index.computeIfAbsent(product.item.getType(), material -> new ArrayList<>()).add(product);
            }
        }
        return index;
    }

    private Map<String, Section> read(YamlConfiguration yaml) {
        Map<String, Section> loaded = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        ConfigurationSection root = yaml.getConfigurationSection("secoes");
        if (root == null) {
            return loaded;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection data = root.getConfigurationSection(id);
            if (data == null) {
                continue;
            }
            Material icon = Items.material(data.getString("icone", "CHEST"));
            Section section = new Section(id, data.getString("nome", id),
                    new ItemStack(icon == null ? Material.CHEST : icon), Items.material(data.getString("borda", "")),
                    data.getBoolean("ativo", true));
            ConfigurationSection items = data.getConfigurationSection("itens");
            for (String key : items == null ? new ArrayList<String>() : items.getKeys(false)) {
                ItemStack item = items.getItemStack(key + ".item");
                if (item == null) {
                    Material material = Items.material(key);
                    if (material == null || material == Material.AIR) {
                        unknown.add(key);
                        continue;
                    }
                    item = new ItemStack(material);
                }
                item.setAmount(1);
                Product product = new Product(id, key, item, validPrice(items.getDouble(key + ".compra", 0.0)),
                        validPrice(items.getDouble(key + ".venda", 0.0)),
                        section.active && items.getBoolean(key + ".ativo", true));
                section.products.put(key, product);
            }
            loaded.put(id, section);
        }
        if (!unknown.isEmpty()) {
            plugin.getLogger().info(FILE + ": " + unknown.size() + " itens nao existem nesta versao do Minecraft e foram"
                    + " ignorados: " + String.join(", ", unknown));
        }
        for (List<Product> sameMaterial : index(loaded).values()) {
            capSellPrices(sameMaterial);
        }
        return loaded;
    }

    private void capSellPrices(List<Product> products) {
        for (Product product : products) {
            for (Product other : products) {
                if (other.buyPrice > 0.0 && other.item.isSimilar(product.item)) {
                    product.cheapestBuy = Math.min(product.cheapestBuy, other.buyPrice);
                }
            }
            if (product.sellPrice > product.cheapestBuy) {
                plugin.getLogger().warning(FILE + ": a venda de " + product.sectionId + "." + product.id
                        + " paga mais do que o item custa na loja. O valor sera limitado ao preco de compra.");
            }
        }
    }

    private static double validPrice(double price) {
        return price > 0.0 && !Double.isInfinite(price) ? price : 0.0;
    }

    /** Secoes que os jogadores veem. */
    List<Section> sections() {
        List<Section> result = allSections();
        result.removeIf(section -> !section.active);
        return result;
    }

    /** Inclui as desativadas. Para a equipe. */
    List<Section> allSections() {
        return new ArrayList<>(sections.values());
    }

    Section section(String id) {
        return find(sections, id);
    }

    /** Ignora maiusculas, porque o arquivo pode ter sido escrito a mao. */
    private static <T> T find(Map<String, T> map, String id) {
        for (Map.Entry<String, T> entry : map.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(id)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private boolean isCurrent(Product product) {
        Section section = sections.get(product.sectionId);
        return product.active && section != null && section.products.get(product.id) == product;
    }

    /** Primeiro produto da loja que compra este item do jogador. Encantado ou renomeado nao conta como o comum. */
    Product sellable(ItemStack item) {
        for (Product product : byMaterial.getOrDefault(item.getType(), Collections.<Product>emptyList())) {
            if (product.sellPrice > 0.0 && product.item.isSimilar(item)) {
                return product;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- precos

    double buyPrice(Player player, Product product) {
        return product.buyPrice * (100.0 - plugin.settings().discountPercent(player)) / 100.0;
    }

    /** Nunca acima do que o proprio jogador pagaria, para bonus e descontos nao gerarem dinheiro infinito. */
    double sellPrice(Player player, Product product) {
        double discount = (100.0 - plugin.settings().discountPercent(player)) / 100.0;
        double withBonus = product.sellPrice * (100.0 + plugin.settings().sellBonusPercent(player)) / 100.0;
        return Math.min(withBonus, product.cheapestBuy * discount);
    }

    /** Compra arredonda para cima e venda para baixo: fracionar nunca da lucro. */
    static double roundUp(double value, boolean decimal) {
        double scale = decimal ? 100.0 : 1.0;
        return Math.ceil(value * scale - ROUNDING) / scale;
    }

    static double roundDown(double value, boolean decimal) {
        double scale = decimal ? 100.0 : 1.0;
        return Math.floor(value * scale + ROUNDING) / scale;
    }

    // ---------------------------------------------------------------- comprar

    String buy(Player player, Product product, int amount) {
        if (!isCurrent(product)) {
            return message("preco-mudou"); // a loja foi editada com o menu aberto
        }
        if (player.getGameMode() == GameMode.CREATIVE) {
            return message("criativo");
        }
        Currency economy = plugin.economy();
        if (economy == null) {
            return message("sem-moeda");
        }
        double total = roundUp(buyPrice(player, product) * amount, economy.isDecimal());
        if (product.buyPrice <= 0.0 || total <= 0.0 || amount < 1) {
            return message("nao-esta-a-venda");
        }
        if (Items.freeSpace(player, product.item) < amount) {
            return message("sem-espaco");
        }
        if (economy.balance(player) < total) {
            return message("sem-saldo", "%total%", economy.format(total));
        }
        try {
            economy.withdraw(player, total, message("extrato-comprou", "%quantidade%", String.valueOf(amount),
                    "%item%", Items.nameOf(product.item)));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao cobrar " + player.getName(), e);
            return message("erro-interno");
        }
        Items.give(player, product.item, amount);
        plugin.history().record(player.getName() + " comprou " + amount + "x " + product.id + " do servidor por " + total);
        return message("servidor-comprou", "%quantidade%", String.valueOf(amount),
                "%item%", Items.nameOf(product.item), "%total%", economy.format(total));
    }

    // ---------------------------------------------------------------- vender

    /** O que o jogador tem no inventario que a loja compra. */
    List<SaleLine> saleLines(Player player) {
        Map<Product, Integer> amounts = new LinkedHashMap<>();
        for (int slot = 0; slot < Items.STORAGE_SLOTS; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            Product product = stack == null || stack.getType() == Material.AIR ? null : sellable(stack);
            if (product != null) {
                amounts.merge(product, stack.getAmount(), Integer::sum);
            }
        }
        List<SaleLine> lines = new ArrayList<>();
        amounts.forEach((product, amount) -> lines.add(line(player, product, amount)));
        return lines;
    }

    static double total(List<SaleLine> lines, Currency economy) {
        double sum = 0.0;
        for (SaleLine line : lines) {
            sum += line.value;
        }
        return roundDown(sum, economy.isDecimal());
    }

    private SaleLine line(Player player, Product product, int amount) {
        return new SaleLine(product, amount, sellPrice(player, product) * amount);
    }

    String sellAll(Player player) {
        return sell(player, saleLines(player));
    }

    /** amount menor que 1 = tudo o que o jogador tiver. */
    String sell(Player player, Product product, int amount) {
        if (!isCurrent(product)) {
            return message("preco-mudou");
        }
        if (product.sellPrice <= 0.0) {
            return message("nao-compramos");
        }
        int owned = Items.count(player, product.item);
        int wanted = amount < 1 ? owned : amount;
        if (owned < 1 || owned < wanted) {
            return message("itens-insuficientes", "%quantidade%", String.valueOf(owned));
        }
        List<SaleLine> lines = new ArrayList<>();
        lines.add(line(player, product, wanted));
        return sell(player, lines);
    }

    private String sell(Player player, List<SaleLine> lines) {
        if (player.getGameMode() == GameMode.CREATIVE) {
            return message("criativo");
        }
        if (lines.isEmpty()) {
            return message("valor-vazio");
        }
        Currency economy = plugin.economy();
        if (economy == null) {
            return message("sem-moeda");
        }
        double total = total(lines, economy);
        if (total <= 0.0) {
            return message("valor-baixo"); // nao tira itens por nada
        }
        String refused = plugin.refuseByDailyLimit(player, economy, total);
        if (refused != null) {
            return refused;
        }
        String sold = lines.size() == 1 ? Items.nameOf(lines.get(0).product.item) : message("itens-variados");
        int amount = 0;
        for (SaleLine line : lines) {
            Items.take(player, line.product.item, line.amount);
            amount += line.amount;
        }
        try {
            economy.deposit(player, total, message("extrato-vendeu", "%quantidade%", String.valueOf(amount), "%item%", sold));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao pagar " + player.getName() + "; itens devolvidos.", e);
            for (SaleLine line : lines) {
                Items.give(player, line.product.item, line.amount);
            }
            return message("erro-interno");
        }
        plugin.recordSale(player, economy.key(), amount, total, economy.format(total));
        for (SaleLine line : lines) {
            plugin.history().record(player.getName() + " vendeu " + line.amount + "x " + line.product.id
                    + " ao servidor (venda total: " + total + ")");
        }
        return message("servidor-vendeu", "%quantidade%", String.valueOf(amount), "%total%", economy.format(total),
                "%item%", sold);
    }

    // ---------------------------------------------------------------- edicao pela equipe

    String createSection(String id, String name, ItemStack hand) {
        if (!id.matches("[a-z0-9_-]{1,32}")) {
            return message("editar-id-invalido");
        }
        if (section(id) != null) {
            return message("editar-secao-existe");
        }
        return edit(yaml -> {
            yaml.set("secoes." + id + ".nome", name);
            yaml.set("secoes." + id + ".icone", isEmpty(hand) ? "CHEST" : hand.getType().name());
        });
    }

    String deleteSection(String id) {
        return section(id) == null ? message("editar-secao-desconhecida")
                : edit(yaml -> yaml.set("secoes." + section(id).id, null));
    }

    String addProduct(String sectionId, ItemStack hand, String buyText, String sellText) {
        Section section = section(sectionId);
        if (section == null) {
            return message("editar-secao-desconhecida");
        }
        if (isEmpty(hand)) {
            return message("mao-vazia");
        }
        for (Product product : section.products.values()) {
            if (product.item.isSimilar(hand)) {
                return message("editar-item-existe", "%item%", product.id);
            }
        }
        ItemStack item = hand.clone();
        item.setAmount(1);
        // Item comum usa o nome do material; item com encantamento, nome etc. e gravado inteiro.
        boolean custom = !item.isSimilar(new ItemStack(item.getType()));
        String id = item.getType().name();
        for (int number = 1; custom && (number == 1 || find(section.products, id) != null); number++) {
            id = item.getType().name() + "_ESPECIAL_" + number;
        }
        return setPrices(section.id, id, custom ? item : null, buyText, sellText);
    }

    String changePrices(String sectionId, String productId, String buyText, String sellText) {
        Section section = section(sectionId);
        Product product = section == null ? null : find(section.products, productId);
        if (product == null) {
            return message(section == null ? "editar-secao-desconhecida" : "editar-item-desconhecido");
        }
        return setPrices(section.id, product.id, null, buyText, sellText);
    }

    private String setPrices(String sectionId, String id, ItemStack customItem, String buyText, String sellText) {
        double buy = Market.parsePrice(buyText, true);
        double sell = Market.parsePrice(sellText, true);
        if (buy < 0.0 || sell < 0.0 || (buy == 0.0 && sell == 0.0)) {
            return message("editar-preco-invalido");
        }
        if (buy > 0.0 && sell > buy) {
            return message("editar-venda-maior");
        }
        return edit(yaml -> {
            String path = "secoes." + sectionId + ".itens." + id;
            yaml.set(path + ".compra", buy);
            yaml.set(path + ".venda", sell);
            if (customItem != null) {
                yaml.set(path + ".item", customItem);
            }
        });
    }

    String removeProduct(String sectionId, String productId) {
        Section section = section(sectionId);
        Product product = section == null ? null : find(section.products, productId);
        if (product == null) {
            return message(section == null ? "editar-secao-desconhecida" : "editar-item-desconhecido");
        }
        return edit(yaml -> yaml.set("secoes." + section.id + ".itens." + product.id, null));
    }

    /** Multiplica varios precos de uma vez. sectionId "tudo" = a loja inteira. */
    String adjustPrices(String sectionId, String which, String percentText) {
        boolean everything = sectionId.equalsIgnoreCase("tudo");
        boolean buying = which.equalsIgnoreCase("compra") || which.equalsIgnoreCase("ambos");
        boolean selling = which.equalsIgnoreCase("venda") || which.equalsIgnoreCase("ambos");
        String number = percentText.replace("%", "").replace(',', '.');
        if (!everything && section(sectionId) == null) {
            return message("editar-secao-desconhecida");
        }
        if ((!buying && !selling) || !number.matches("[+-]?\\d{1,4}(\\.\\d{1,2})?") || Double.parseDouble(number) <= -100.0) {
            return message("reajuste-invalido");
        }
        double factor = 1.0 + Double.parseDouble(number) / 100.0;
        Map<String, Double> changes = new LinkedHashMap<>();
        int count = 0;
        for (Section section : everything ? allSections() : Collections.singletonList(section(sectionId))) {
            for (Product product : section.products.values()) {
                double buy = buying ? adjusted(product.buyPrice, factor) : product.buyPrice;
                double sell = selling ? adjusted(product.sellPrice, factor) : product.sellPrice;
                if (buy > 0.0 && sell > buy) {
                    return message("reajuste-venda-maior", "%item%", section.id + " " + product.id);
                }
                String path = "secoes." + section.id + ".itens." + product.id;
                changes.put(path + ".compra", buy);
                changes.put(path + ".venda", sell);
                count++;
            }
        }
        if (backup() == null) {
            return message("erro-interno");
        }
        int changed = count;
        String result = edit(yaml -> changes.forEach(yaml::set));
        return result.equals(message("editar-feito")) ? message("reajuste-feito", "%quantidade%", String.valueOf(changed)) : result;
    }

    /** 0 continua 0 (nao vende ou nao compra); os outros nunca chegam a 0 por arredondamento. */
    private static double adjusted(double price, double factor) {
        return price <= 0.0 ? 0.0 : Math.max(0.0001, Math.round(price * factor * 10000.0) / 10000.0);
    }

    /** Copia o arquivo atual para backups/ antes de uma mudanca grande. null = falhou, nao continue. */
    private String backup() {
        String name = "loja-servidor-" + LocalDateTime.now(plugin.settings().zone())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".yml";
        File target = new File(plugin.getDataFolder(), "backups/" + name);
        try {
            Files.createDirectories(target.getParentFile().toPath());
            Files.copy(file.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return name;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao fazer backup; nada foi mudado.", e);
            return null;
        }
    }

    /** Troca a loja inteira pelo catalogo que vem no LojaPlus, guardando a antiga em backups/. */
    String resetToDefault() {
        String backup = backup();
        if (backup == null) {
            return message("erro-interno");
        }
        plugin.saveResource(FILE, true);
        return load() ? imported(products(), sections.size(), backup) : message("erro-interno");
    }

    private int products() {
        int count = 0;
        for (Section section : sections.values()) {
            count += section.products.size();
        }
        return count;
    }

    private String imported(int items, int sectionCount, String backup) {
        return message("importar-feito", "%itens%", String.valueOf(items),
                "%secoes%", String.valueOf(sectionCount), "%backup%", backup);
    }

    /** Troca a loja inteira pela importada, guardando a antiga em backups/. */
    String replaceWith(ShopImporter imported) {
        String backup = backup();
        if (backup == null) {
            return message("erro-interno");
        }
        try {
            Items.saveSafely(imported.shop, file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao gravar a loja importada", e);
            return message("erro-interno");
        }
        return load() ? imported(imported.items, imported.sections, backup) : message("erro-interno");
    }

    /** Liga ou desliga um item, ou a secao inteira se productId for null. Precos e lojas dos jogadores nao mudam. */
    String setActive(String sectionId, String productId, ItemStack hand, boolean active) {
        Section section = section(sectionId);
        if (section == null) {
            return message("editar-secao-desconhecida");
        }
        if (productId == null) {
            String result = edit(yaml -> yaml.set("secoes." + section.id + ".ativo", active));
            return result.equals(message("editar-feito"))
                    ? message(active ? "secao-ativada" : "secao-desativada", "%secao%", section.id) : result;
        }
        Product product = find(section.products, productId);
        if (product == null && productId.equalsIgnoreCase("mao") && !isEmpty(hand)) {
            for (Product candidate : section.products.values()) {
                if (candidate.item.isSimilar(hand)) {
                    product = candidate;
                }
            }
        }
        if (product == null) {
            return message("editar-item-desconhecido");
        }
        String id = product.id;
        String result = edit(yaml -> yaml.set("secoes." + section.id + ".itens." + id + ".ativo", active));
        return result.equals(message("editar-feito"))
                ? message(active ? "item-ativado" : "item-desativado", "%item%", id, "%secao%", section.id) : result;
    }

    /** Uma linha por secao com algo desativado. */
    List<String> disabledLines() {
        List<String> lines = new ArrayList<>();
        for (Section section : sections.values()) {
            List<String> ids = new ArrayList<>();
            for (Product product : section.products.values()) {
                if (!product.active) {
                    ids.add(product.id);
                }
            }
            if (!section.active) {
                lines.add(message("desativados-secao", "%secao%", section.id));
            } else if (!ids.isEmpty()) {
                lines.add(message("desativados-itens", "%secao%", section.id, "%itens%", String.join(", ", ids)));
            }
        }
        return lines;
    }

    private interface Change {
        void apply(YamlConfiguration yaml);
    }

    /** Altera o arquivo em disco e recarrega, para nao perder o que foi editado a mao. */
    private String edit(Change change) {
        try {
            YamlConfiguration yaml = open();
            change.apply(yaml);
            Items.saveSafely(yaml, file);
            apply(read(yaml));
            return message("editar-feito");
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao editar " + FILE, e);
            return message("erro-interno");
        }
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.getType() == Material.AIR;
    }

    private String message(String key, String... replacements) {
        return plugin.settings().message(key, replacements);
    }
}
