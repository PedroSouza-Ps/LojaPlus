package br.lojaplus;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Regras do mercado entre jogadores.
 * Regra geral das operacoes: valida, grava em disco e so depois entrega/retira itens.
 * Se a gravacao falhar, nada muda. Os metodos devolvem a mensagem para o jogador.
 */
final class Market {
    /** Prefixo padrao que o Floodgate poe no nome de quem joga no Bedrock. */
    static final String BEDROCK_PREFIX = ".";

    private final LojaPlus plugin;
    private final File folder;
    /** Inclui registros fechados (bloqueio, devolucao). Para lojas abertas, use shopOf. */
    private final Map<UUID, PlayerShop> shops = new HashMap<>();
    /** Donos cujo arquivo nao pode ser lido: nao deixamos criar outra loja por cima. */
    private final Set<String> unreadable = new HashSet<>();

    Market(LojaPlus plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "mercado");
    }

    // ---------------------------------------------------------------- leitura

    void load() {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            try {
                YamlConfiguration yaml = new YamlConfiguration();
                yaml.load(file);
                PlayerShop shop = PlayerShop.fromYaml(yaml);
                shops.put(shop.owner, shop);
            } catch (IOException | InvalidConfigurationException e) {
                unreadable.add(file.getName());
                plugin.getLogger().log(Level.SEVERE, "Loja ignorada, arquivo ilegivel (nao foi alterado): " + file, e);
            }
        }
    }

    PlayerShop shopOf(UUID owner) {
        PlayerShop shop = shops.get(owner);
        return shop == null || shop.closed ? null : shop;
    }

    /** Loja que outros jogadores podem ver: aberta e com o dono liberado para vender. */
    PlayerShop publicShopOf(UUID owner) {
        PlayerShop shop = shopOf(owner);
        return shop == null || shop.blocked ? null : shop;
    }

    PlayerShop findByName(String name) {
        PlayerShop shop = findRecord(name);
        return shop == null || shop.closed ? null : shop;
    }

    /** Como findByName, mas inclui registros fechados. Para a equipe. */
    PlayerShop findRecord(String name) {
        PlayerShop bedrock = null;
        for (PlayerShop shop : shops.values()) {
            if (shop.ownerName.equalsIgnoreCase(name)) {
                return shop;
            }
            if (shop.ownerName.equalsIgnoreCase(BEDROCK_PREFIX + name)) {
                bedrock = shop; // "Ana" tambem acha ".Ana", se nao houver uma Ana do Java
            }
        }
        return bedrock;
    }

    /** Lojas com algo a venda, em ordem alfabetica. */
    List<PlayerShop> openShops() {
        List<PlayerShop> open = new ArrayList<>();
        for (PlayerShop shop : shops.values()) {
            if (!shop.closed && !shop.blocked && shop.offers.values().stream().anyMatch(offer -> offer.stock > 0)) {
                open.add(shop);
            }
        }
        open.sort(Comparator.comparing(shop -> shop.ownerName, String.CASE_INSENSITIVE_ORDER));
        return open;
    }

    // ---------------------------------------------------------------- dono da loja

    String create(Player player) {
        PlayerShop old = shops.get(player.getUniqueId());
        if (old != null) {
            if (old.blocked) {
                return message("bloqueado");
            }
            if (!old.closed) {
                return message("loja-ja-existe");
            }
            old.closed = false; // reabre mantendo devolucoes e valores pendentes
            if (!save(old)) {
                old.closed = true;
                return message("erro-interno");
            }
            return message("loja-criada");
        }
        PlayerShop shop = new PlayerShop(player.getUniqueId(), player.getName());
        if (unreadable.contains(fileOf(shop).getName()) || !save(shop)) {
            return message("erro-interno");
        }
        shops.put(shop.owner, shop);
        return message("loja-criada");
    }

    /** /padditem: anuncia o item da mao. */
    String addOffer(Player player, String amountText, String priceText) {
        Currency economy = economy();
        ItemStack hand = player.getInventory().getItemInMainHand();
        return addOffer(player, hand == null ? null : hand.clone(), parseAmount(amountText),
                parsePrice(priceText, economy == null || economy.isDecimal()));
    }

    String addOffer(Player player, ItemStack item, int amount, double price) {
        PlayerShop shop = shopOf(player.getUniqueId());
        if (shop == null) {
            return message("sem-loja");
        }
        if (shop.blocked) {
            return message("bloqueado");
        }
        if (player.getGameMode() == GameMode.CREATIVE) {
            return message("criativo");
        }
        if (shop.offers.size() >= settings().maxOffers()) {
            return message("loja-cheia", "%limite%", String.valueOf(settings().maxOffers()));
        }
        if (amount < 1) {
            return message("quantidade-invalida");
        }
        Currency economy = economy();
        if (economy == null) {
            return message("sem-moeda");
        }
        if (!isAllowedPrice(price)) {
            return invalidPrice(economy);
        }
        if (item == null || item.getType() == Material.AIR) {
            return message("mao-vazia");
        }
        if (settings().isForbidden(item.getType())) {
            return message("item-proibido");
        }
        int owned = Items.count(player, item);
        if (owned < amount) {
            return message("itens-insuficientes", "%quantidade%", String.valueOf(owned));
        }
        PlayerShop.Offer offer = new PlayerShop.Offer(shop.nextId++, item, price, amount);
        shop.offers.put(offer.id, offer);
        if (!save(shop)) {
            shop.offers.remove(offer.id);
            return message("erro-interno");
        }
        Items.take(player, item, amount);
        return message("item-adicionado", "%id%", String.valueOf(offer.id),
                "%quantidade%", String.valueOf(amount), "%item%", Items.nameOf(item), "%preco%", economy.format(price));
    }

    private boolean isAllowedPrice(double price) {
        return price >= settings().minPrice() && price <= settings().maxPrice();
    }

    private String invalidPrice(Currency economy) {
        return message("preco-invalido", "%minimo%", economy.format(settings().minPrice()),
                "%maximo%", economy.format(settings().maxPrice()));
    }

    /** Mantem id e estoque. Quem estiver com o menu aberto no preco velho nao consegue comprar por ele. */
    String changePrice(Player player, int offerId, double price) {
        PlayerShop shop = shopOf(player.getUniqueId());
        PlayerShop.Offer old = shop == null ? null : shop.offers.get(offerId);
        Currency economy = economy();
        if (old == null || economy == null) {
            return message(economy == null ? "sem-moeda" : shop == null ? "sem-loja" : "id-invalido");
        }
        if (shop.blocked) {
            return message("bloqueado");
        }
        if (!isAllowedPrice(price)) {
            return invalidPrice(economy);
        }
        shop.offers.put(offerId, new PlayerShop.Offer(offerId, old.item, price, old.stock));
        if (!save(shop)) {
            shop.offers.put(offerId, old);
            return message("erro-interno");
        }
        return message("preco-alterado", "%item%", Items.nameOf(old.item), "%preco%", economy.format(price));
    }

    boolean hasReturns(UUID owner) {
        PlayerShop shop = shops.get(owner);
        return shop != null && !shop.returns.isEmpty();
    }

    String restock(Player player, String idText, String amountText) {
        PlayerShop shop = shopOf(player.getUniqueId());
        if (shop == null) {
            return message("sem-loja");
        }
        if (shop.blocked) {
            return message("bloqueado");
        }
        if (player.getGameMode() == GameMode.CREATIVE) {
            return message("criativo");
        }
        PlayerShop.Offer offer = shop.offers.get(parseAmount(idText));
        if (offer == null) {
            return message("id-invalido");
        }
        int owned = Items.count(player, offer.item);
        int amount = amountText == null ? owned : parseAmount(amountText);
        if (amountText != null && amount < 1) {
            return message("quantidade-invalida");
        }
        if (owned == 0 || owned < amount) {
            return message("itens-insuficientes", "%quantidade%", String.valueOf(owned));
        }
        offer.stock += amount;
        if (!save(shop)) {
            offer.stock -= amount;
            return message("erro-interno");
        }
        Items.take(player, offer.item, amount);
        return message("item-reposto", "%quantidade%", String.valueOf(amount),
                "%item%", Items.nameOf(offer.item), "%estoque%", String.valueOf(offer.stock));
    }

    String removeOffer(Player player, String idText) {
        PlayerShop shop = shopOf(player.getUniqueId());
        if (shop == null) {
            return message("sem-loja");
        }
        PlayerShop.Offer offer = shop.offers.get(parseAmount(idText));
        if (offer == null) {
            return message("id-invalido");
        }
        int left = withdrawStock(player, shop, offer);
        if (left < 0) {
            return message("erro-interno");
        }
        return left == 0
                ? message("item-removido", "%item%", Items.nameOf(offer.item))
                : message("sem-espaco-devolver", "%quantidade%", String.valueOf(left), "%item%", Items.nameOf(offer.item));
    }

    String removeShop(Player player) {
        PlayerShop shop = shopOf(player.getUniqueId());
        if (shop == null) {
            return message("sem-loja");
        }
        for (PlayerShop.Offer offer : new ArrayList<>(shop.offers.values())) {
            int left = withdrawStock(player, shop, offer);
            if (left < 0) {
                return message("erro-interno");
            }
            if (left > 0) {
                return message("sem-espaco-devolver", "%quantidade%", String.valueOf(left), "%item%", Items.nameOf(offer.item));
            }
        }
        payPending(player);
        return close(shop) ? message("loja-removida") : message("erro-interno");
    }

    /** Fecha a loja. O arquivo so e apagado se nao houver bloqueio, devolucao nem valor pendente. */
    private boolean close(PlayerShop shop) {
        boolean wasClosed = shop.closed;
        shop.closed = true;
        if (shop.isEmptyRecord() ? delete(shop) : save(shop)) {
            return true;
        }
        shop.closed = wasClosed;
        return false;
    }

    /** Entrega ao dono o que a equipe tirou da loja dele. */
    String collect(Player player) {
        PlayerShop shop = shops.get(player.getUniqueId());
        if (shop == null || shop.returns.isEmpty()) {
            return message("nada-a-recolher");
        }
        while (!shop.returns.isEmpty()) {
            PlayerShop.Returned next = shop.returns.get(0);
            int amount = Math.min(next.amount, Items.freeSpace(player, next.item));
            if (amount == 0 && next.amount > 0) {
                return message("recolher-sem-espaco");
            }
            next.amount -= amount;
            boolean finished = next.amount == 0;
            if (finished) {
                shop.returns.remove(0);
            }
            if (!save(shop)) {
                next.amount += amount;
                if (finished) {
                    shop.returns.add(0, next);
                }
                return message("erro-interno");
            }
            Items.give(player, next.item, amount);
        }
        if (shop.closed) {
            close(shop); // apaga o arquivo se nao sobrou nada
        }
        return message("recolhido");
    }

    // ---------------------------------------------------------------- equipe

    String adminRemoveOffer(PlayerShop shop, String idText) {
        PlayerShop.Offer offer = shop.offers.get(parseAmount(idText));
        if (offer == null) {
            return message("admin-id-invalido");
        }
        shop.offers.remove(offer.id);
        PlayerShop.Returned returned = new PlayerShop.Returned(offer.item, offer.stock);
        if (offer.stock > 0) {
            shop.returns.add(returned);
        }
        if (!save(shop)) {
            shop.offers.put(offer.id, offer);
            shop.returns.remove(returned);
            return message("erro-interno");
        }
        notifyReturns(shop);
        return message("admin-item-removido", "%id%", String.valueOf(offer.id), "%item%", Items.nameOf(offer.item),
                "%quantidade%", String.valueOf(offer.stock), "%jogador%", shop.ownerName);
    }

    String adminRemoveShop(PlayerShop shop) {
        Map<Integer, PlayerShop.Offer> offers = new HashMap<>(shop.offers);
        List<PlayerShop.Returned> added = new ArrayList<>();
        for (PlayerShop.Offer offer : shop.offers.values()) {
            if (offer.stock > 0) {
                added.add(new PlayerShop.Returned(offer.item, offer.stock));
            }
        }
        shop.offers.clear();
        shop.returns.addAll(added);
        if (!close(shop)) {
            shop.offers.putAll(offers);
            shop.returns.removeAll(added);
            return message("erro-interno");
        }
        notifyReturns(shop);
        return message("admin-loja-removida", "%jogador%", shop.ownerName);
    }

    /** Bloquear esconde a loja e impede novas vendas; os itens continuam do dono. */
    String adminSetBlocked(UUID owner, String name, boolean blocked) {
        PlayerShop shop = shops.get(owner);
        if (shop == null) {
            shop = new PlayerShop(owner, name);
            shop.closed = true;
        }
        if (shop.blocked == blocked) {
            return message(blocked ? "admin-ja-bloqueado" : "admin-nao-bloqueado", "%jogador%", shop.ownerName);
        }
        if (unreadable.contains(fileOf(shop).getName())) {
            return message("erro-interno");
        }
        shop.blocked = blocked;
        if (!(shop.isEmptyRecord() ? delete(shop) : save(shop))) {
            shop.blocked = !blocked;
            return message("erro-interno");
        }
        if (!shop.isEmptyRecord()) {
            shops.put(owner, shop);
        }
        Player online = Bukkit.getPlayer(owner);
        if (online != null) {
            online.sendMessage(message(blocked ? "bloqueado" : "desbloqueado"));
        }
        return message(blocked ? "admin-bloqueado" : "admin-desbloqueado", "%jogador%", shop.ownerName);
    }

    private void notifyReturns(PlayerShop shop) {
        Player online = Bukkit.getPlayer(shop.owner);
        if (online != null && !shop.returns.isEmpty()) {
            online.sendMessage(message("devolucao-aviso"));
        }
    }

    /** Devolve ao dono o que couber. Retorna quanto ficou na loja, ou -1 se nao deu para gravar. */
    private int withdrawStock(Player player, PlayerShop shop, PlayerShop.Offer offer) {
        int amount = Math.min(offer.stock, Items.freeSpace(player, offer.item));
        offer.stock -= amount;
        if (offer.stock == 0) {
            shop.offers.remove(offer.id);
        }
        if (!save(shop)) {
            offer.stock += amount;
            shop.offers.put(offer.id, offer);
            return -1;
        }
        Items.give(player, offer.item, amount);
        return offer.stock;
    }

    // ---------------------------------------------------------------- comprador

    /** shownPrice = o preco por unidade que o comprador viu no menu. */
    String buy(Player buyer, UUID owner, int offerId, int amount, double shownPrice) {
        PlayerShop shop = publicShopOf(owner);
        PlayerShop.Offer offer = shop == null ? null : shop.offers.get(offerId);
        if (offer == null || amount < 1 || offer.stock < amount) {
            return message("sem-estoque"); // o menu podia estar desatualizado
        }
        if (offer.price != shownPrice) {
            return message("preco-mudou");
        }
        if (buyer.getUniqueId().equals(owner)) {
            return message("propria-loja");
        }
        if (buyer.getGameMode() == GameMode.CREATIVE) {
            return message("criativo");
        }
        if (Items.freeSpace(buyer, offer.item) < amount) {
            return message("sem-espaco");
        }
        Currency economy = economy();
        if (economy == null) {
            return message("sem-moeda");
        }
        double total = cents(offer.price * amount);
        if (economy.balance(buyer) < total) {
            return message("sem-saldo", "%total%", economy.format(total));
        }

        offer.stock -= amount;
        if (!save(shop)) {
            offer.stock += amount;
            return message("erro-interno");
        }
        try {
            economy.withdraw(buyer, total, message("extrato-comprou-de", "%quantidade%", String.valueOf(amount),
                    "%item%", Items.nameOf(offer.item), "%jogador%", shop.ownerName));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao cobrar " + buyer.getName(), e);
            offer.stock += amount;
            save(shop);
            return message("erro-interno");
        }
        Items.give(buyer, offer.item, amount);

        double earned = afterTax(total, economy.isDecimal());
        paySeller(shop, economy, earned, message("extrato-vendeu-para", "%quantidade%", String.valueOf(amount),
                "%item%", Items.nameOf(offer.item), "%jogador%", buyer.getName()));
        Player seller = Bukkit.getPlayer(owner);
        if (seller != null) {
            seller.sendMessage(message("venda-feita", "%jogador%", buyer.getName(),
                    "%quantidade%", String.valueOf(amount), "%item%", Items.nameOf(offer.item),
                    "%total%", economy.format(earned)));
        }
        plugin.history().record(buyer.getName() + " comprou " + amount + "x " + Items.nameOf(offer.item) + " de "
                + shop.ownerName + " por " + total);
        return message("compra-feita", "%quantidade%", String.valueOf(amount), "%item%", Items.nameOf(offer.item),
                "%jogador%", shop.ownerName, "%total%", economy.format(total));
    }

    /**
     * O deposito pode falhar: o Vault recusou, ou o arquivo de saldo nao pode ser gravado. Nesse caso o valor fica guardado na loja e e pago quando o dono entrar.
     */
    private void paySeller(PlayerShop shop, Currency economy, double amount, String reason) {
        if (amount <= 0.0) {
            return;
        }
        try {
            economy.deposit(Bukkit.getOfflinePlayer(shop.owner), amount, reason);
        } catch (RuntimeException e) {
            shop.pending = cents(shop.pending + amount);
            save(shop);
        }
    }

    /** Paga vendas guardadas e atualiza o nome do dono. Chamado quando o jogador entra. */
    void onJoin(Player player) {
        PlayerShop shop = shops.get(player.getUniqueId());
        if (shop == null) {
            return;
        }
        if (!shop.ownerName.equals(player.getName())) {
            shop.ownerName = player.getName();
            save(shop);
        }
        payPending(player);
        notifyReturns(shop);
        if (shop.isEmptyRecord()) {
            delete(shop);
        }
    }

    private void payPending(Player player) {
        PlayerShop shop = shops.get(player.getUniqueId());
        Currency economy = economy();
        if (shop.pending <= 0.0 || economy == null) {
            return;
        }
        double amount = shop.pending;
        shop.pending = 0.0;
        if (!save(shop)) {
            shop.pending = amount;
            return;
        }
        try {
            economy.deposit(player, amount, message("extrato-pendente"));
            player.sendMessage(message("pendente-pago", "%total%", economy.format(amount)));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao pagar vendas pendentes de " + player.getName(), e);
            shop.pending = amount;
            save(shop);
        }
    }

    // ---------------------------------------------------------------- dinheiro

    /** O dinheiro do LojaPlus, se ligado; senao, o do Vault. null se nao ha nenhum. */
    Currency economy() {
        return plugin.ownMoney() ? plugin.bank() : externalEconomy();
    }

    /** Dinheiro de outro plugin. Procura a cada uso porque ele pode se registrar depois do nosso. */
    Currency externalEconomy() {
        return Bukkit.getPluginManager().isPluginEnabled("Vault") ? VaultCurrency.find() : null;
    }

    static double cents(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private double afterTax(double total, boolean decimal) {
        double earned = cents(total * (100.0 - settings().taxPercent()) / 100.0);
        return decimal ? earned : Math.floor(earned);
    }

    /** Aceita 10, 10.50 e 10,50. "1.000" e recusado por ser ambiguo. Retorna -1 se invalido. */
    static double parsePrice(String text, boolean decimal) {
        if (!text.matches(decimal ? "\\d{1,12}([.,]\\d{1,2})?" : "\\d{1,12}")) {
            return -1.0;
        }
        return Double.parseDouble(text.replace(',', '.'));
    }

    static int parseAmount(String text) {
        return text.matches("\\d{1,6}") ? Integer.parseInt(text) : -1;
    }

    // ---------------------------------------------------------------- arquivo

    private File fileOf(PlayerShop shop) {
        return new File(folder, shop.owner + ".yml");
    }

    private boolean save(PlayerShop shop) {
        File file = fileOf(shop);
        try {
            Items.saveSafely(shop.toYaml(), file);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao salvar " + file, e);
            return false;
        }
    }

    private boolean delete(PlayerShop shop) {
        try {
            Files.deleteIfExists(fileOf(shop).toPath());
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao apagar " + fileOf(shop), e);
            return false;
        }
        shops.remove(shop.owner);
        return true;
    }

    private Settings settings() {
        return plugin.settings();
    }

    private String message(String key, String... replacements) {
        return settings().message(key, replacements);
    }
}
