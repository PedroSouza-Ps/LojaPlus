package br.lojaplus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Telas para o jogador cuidar da propria loja (/pminhaloja) sem digitar comandos.
 * As regras ficam em Market, as mesmas dos comandos: aqui so se escolhe o que fazer.
 */
final class OwnerMenus {
    private static final int[] QUANTITIES = {1, 8, 16, 32, 64};

    private final LojaPlus plugin;
    private final Market market;
    private final MarketMenus menus;

    OwnerMenus(LojaPlus plugin, Market market, MarketMenus menus) {
        this.plugin = plugin;
        this.market = market;
        this.menus = menus;
    }

    // ---------------------------------------------------------------- tela principal

    void openShop(Player player, int page) {
        Currency economy = market.economy();
        if (economy == null) {
            menus.tell(player, text("sem-moeda"));
            return;
        }
        PlayerShop shop = market.shopOf(player.getUniqueId());
        if (shop == null) {
            openCreate(player);
            return;
        }
        List<PlayerShop.Offer> offers = new ArrayList<>(shop.offers.values());
        MarketMenus.Menu menu = menus.page(player, offers, page, text("titulo-minha-loja"), border(), false,
                this::openShop, (offer, current) -> new MarketMenus.Icon(MarketMenus.describe(offer.item,
                        text("menu-preco", "%preco%", economy.format(offer.price)),
                        text("menu-estoque", "%estoque%", String.valueOf(offer.stock)),
                        text("menu-id", "%id%", String.valueOf(offer.id)),
                        text("minha-editar")), () -> openOffer(player, offer.id, current)));
        menu.chestOnly = offers.stream().anyMatch(offer -> offer.item.hasItemMeta());
        if (offers.isEmpty()) {
            menu.put(22, MarketMenus.button(Material.PAPER, text("minha-vazia")), null);
        }
        if (shop.blocked) {
            menu.put(4, MarketMenus.button(Material.PAPER, text("bloqueado")), null);
        }
        menu.put(47, action(Material.EMERALD, "minha-anunciar", "minha-anunciar-descricao"), () -> openPick(player, 0));
        putReturns(player, menu, 48, () -> openShop(player, page));
        menu.put(49, menus.backButton(), () -> goBack(player));
        ItemStack balance = menus.balanceIcon(player);
        if (balance != null) {
            menu.put(51, balance, null);
        }
        menu.put(52, action(Material.REDSTONE_BLOCK, "minha-fechar", "minha-fechar-descricao"), () -> openClose(player));
        menus.show(player, menu);
    }

    private void goBack(Player player) {
        if (plugin.settings().marketEnabled()) {
            menus.openHome(player);
        } else {
            menus.close(player);
        }
    }

    private void openCreate(Player player) {
        MarketMenus.Menu menu = small("titulo-minha-loja");
        menu.put(13, action(Material.CHEST, "minha-criar", "minha-criar-descricao"), () -> {
            menus.tell(player, market.create(player));
            if (market.shopOf(player.getUniqueId()) != null) {
                openShop(player, 0);
            }
        });
        putReturns(player, menu, 15, () -> openShop(player, 0));
        menu.put(22, menus.backButton(), () -> goBack(player));
        menus.show(player, menu);
    }

    /** Botao para pegar o que a equipe tirou da loja; so aparece se houver algo. */
    private void putReturns(Player player, MarketMenus.Menu menu, int slot, Runnable reopen) {
        if (market.hasReturns(player.getUniqueId())) {
            menu.put(slot, action(Material.CHEST_MINECART, "minha-recolher", "minha-recolher-descricao"), () -> {
                menus.tell(player, market.collect(player));
                reopen.run();
            });
        }
    }

    private void openClose(Player player) {
        MarketMenus.Menu menu = small("titulo-fechar-loja");
        menu.put(11, action(Material.LIME_DYE, "minha-fechar-sim", "minha-fechar-descricao"), () -> {
            menus.tell(player, market.removeShop(player));
            openShop(player, 0);
        });
        menu.put(15, MarketMenus.button(Material.RED_DYE, text("minha-fechar-nao")), () -> openShop(player, 0));
        menus.show(player, menu);
    }

    // ---------------------------------------------------------------- um anuncio

    void openOffer(Player player, int offerId, int page) {
        PlayerShop.Offer offer = ownOffer(player, offerId);
        Currency economy = market.economy();
        if (offer == null || economy == null) {
            openShop(player, page);
            return;
        }
        int owned = Items.count(player, offer.item);
        MarketMenus.Menu menu = menus.menu(45, text("titulo-anuncio"));
        MarketMenus.frame(menu, 5, border());
        menu.chestOnly = offer.item.hasItemMeta();
        menu.put(13, MarketMenus.describe(offer.item,
                text("menu-preco", "%preco%", economy.format(offer.price)),
                text("menu-estoque", "%estoque%", String.valueOf(offer.stock)),
                text("menu-id", "%id%", String.valueOf(offer.id))), null);
        menu.put(29, MarketMenus.describe(MarketMenus.button(Material.HOPPER, text("minha-repor")),
                text("menu-voce-tem", "%quantidade%", String.valueOf(owned)), text("minha-repor-descricao")), () -> {
            menus.tell(player, market.restock(player, String.valueOf(offerId), null));
            openOffer(player, offerId, page);
        });
        menu.put(31, action(Material.NAME_TAG, "minha-preco", "minha-preco-descricao"), () ->
                openPrice(player, offer.item, offer.price, () -> openOffer(player, offerId, page), price -> {
                    menus.tell(player, market.changePrice(player, offerId, price));
                    openOffer(player, offerId, page);
                }));
        menu.put(33, action(Material.REDSTONE_BLOCK, "minha-remover", "minha-remover-descricao"), () -> {
            menus.tell(player, market.removeOffer(player, String.valueOf(offerId)));
            openOffer(player, offerId, page); // volta para a loja se o anuncio saiu por completo
        });
        menu.put(40, menus.backButton(), () -> openShop(player, page));
        menus.show(player, menu);
    }

    private PlayerShop.Offer ownOffer(Player player, int offerId) {
        PlayerShop shop = market.shopOf(player.getUniqueId());
        return shop == null ? null : shop.offers.get(offerId);
    }

    // ---------------------------------------------------------------- anunciar: item -> quantidade -> preco

    private void openPick(Player player, int page) {
        List<ItemStack> items = Items.distinct(player);
        items.removeIf(item -> plugin.settings().isForbidden(item.getType()));
        MarketMenus.Menu menu = menus.page(player, items, page, text("titulo-escolher-item"), border(), false,
                this::openPick, (item, current) -> {
            ItemStack icon = MarketMenus.describe(item,
                    text("menu-voce-tem", "%quantidade%", String.valueOf(Items.count(player, item))),
                    text("minha-escolher"));
            return new MarketMenus.Icon(icon, () -> openAmount(player, item, current));
        });
        menu.chestOnly = items.stream().anyMatch(ItemStack::hasItemMeta);
        if (items.isEmpty()) {
            menu.put(22, MarketMenus.button(Material.PAPER, text("minha-sem-itens")), null);
        }
        menu.put(49, menus.backButton(), () -> openShop(player, 0));
        menus.show(player, menu);
    }

    private void openAmount(Player player, ItemStack item, int page) {
        int owned = Items.count(player, item);
        if (owned < 1) {
            openPick(player, page);
            return;
        }
        MarketMenus.Menu menu = small("titulo-quantidade-anuncio");
        menu.chestOnly = item.hasItemMeta();
        menu.put(4, MarketMenus.describe(item, text("menu-voce-tem", "%quantidade%", String.valueOf(owned))), null);
        for (int i = 0; i < QUANTITIES.length; i++) {
            if (QUANTITIES[i] < owned) {
                putAmount(player, menu, 10 + i, item, QUANTITIES[i], page);
            }
        }
        putAmount(player, menu, 16, item, owned, page); // tudo o que ele tem
        menu.put(22, menus.backButton(), () -> openPick(player, page));
        menus.show(player, menu);
    }

    private void putAmount(Player player, MarketMenus.Menu menu, int slot, ItemStack item, int amount, int page) {
        ItemStack icon = MarketMenus.rename(item, text("minha-quantidade", "%quantidade%", String.valueOf(amount)));
        icon.setAmount(Math.min(amount, item.getMaxStackSize()));
        menu.put(slot, icon, () -> openPrice(player, item, 1.0, () -> openAmount(player, item, page), price -> {
            menus.tell(player, market.addOffer(player, item, amount, price));
            openShop(player, 0);
        }));
    }

    // ---------------------------------------------------------------- escolher preco

    /** O preco muda na mesma tela, sem reabrir, para o cursor nao sair do lugar. */
    private void openPrice(Player player, ItemStack item, double start, Runnable back, DoubleConsumer confirm) {
        Currency economy = market.economy();
        if (economy == null) {
            menus.tell(player, text("sem-moeda"));
            return;
        }
        if (menus.usesForms(player)) {
            typePrice(player, item, allowed(start, economy), economy, back, confirm);
            return;
        }
        MarketMenus.Menu menu = menus.menu(45, text("titulo-preco"));
        MarketMenus.frame(menu, 5, border());
        double[] price = {allowed(start, economy)};
        Runnable refresh = () -> menu.put(13, MarketMenus.describe(item,
                text("menu-preco", "%preco%", economy.format(price[0]))), null);
        refresh.run();
        int[] slots = {19, 20, 21, 23, 24, 25, 28, 34};
        double[] steps = {-100, -10, -1, 1, 10, 100, -1000, 1000};
        for (int i = 0; i < slots.length; i++) {
            double step = steps[i];
            String label = text(step > 0 ? "preco-mais" : "preco-menos", "%valor%", economy.format(Math.abs(step)));
            menu.put(slots[i], MarketMenus.button(step > 0 ? Material.LIME_DYE : Material.RED_DYE, label), () -> {
                // partindo do minimo (0,01), +10 vira 10, e nao 10,01
                boolean fromMinimum = step > 0 && price[0] < 1.0 && price[0] == allowed(0.0, economy);
                price[0] = allowed((fromMinimum ? 0.0 : price[0]) + step, economy);
                refresh.run();
            });
        }
        menu.put(30, MarketMenus.button(Material.ORANGE_DYE, text("preco-dividir")), () -> {
            price[0] = allowed(price[0] / 10.0, economy);
            refresh.run();
        });
        menu.put(32, MarketMenus.button(Material.LIGHT_BLUE_DYE, text("preco-multiplicar")), () -> {
            price[0] = allowed(price[0] * 10.0, economy);
            refresh.run();
        });
        menu.put(39, menus.backButton(), back);
        menu.put(41, MarketMenus.button(Material.EMERALD_BLOCK, text("preco-confirmar")), () -> confirm.accept(price[0]));
        menus.show(player, menu);
    }

    /** No Bedrock o jogador digita o preco, em vez de somar com botoes. */
    private void typePrice(Player player, ItemStack item, double start, Currency economy, Runnable back,
                           DoubleConsumer confirm) {
        String initial = start == Math.floor(start) ? String.valueOf((long) start) : String.valueOf(start);
        menus.askText(player, text("titulo-preco"), text("preco-digite", "%item%", Items.titleOf(item)), initial, typed -> {
            double price = Market.parsePrice(typed.trim(), economy.isDecimal());
            if (price < 0.0) {
                menus.tell(player, text("valor-invalido"));
                typePrice(player, item, start, economy, back, confirm);
            } else {
                confirm.accept(price); // o Market confere o minimo e o maximo
            }
        }, back);
    }

    /** Arredonda e mantem entre o minimo e o maximo do config.yml. */
    private double allowed(double price, Currency economy) {
        double minimum = plugin.settings().minPrice();
        double maximum = plugin.settings().maxPrice();
        double rounded = Market.cents(price);
        if (!economy.isDecimal()) {
            minimum = Math.ceil(minimum);
            maximum = Math.floor(maximum);
            rounded = Math.floor(rounded);
        }
        return Math.max(minimum, Math.min(maximum, rounded));
    }

    // ---------------------------------------------------------------- montagem

    private MarketMenus.Menu small(String title) {
        MarketMenus.Menu menu = menus.menu(27, text(title));
        MarketMenus.frame(menu, 3, border());
        return menu;
    }

    private ItemStack action(Material material, String name, String description) {
        return MarketMenus.describe(MarketMenus.button(material, text(name)), text(description));
    }

    private Material border() {
        return plugin.settings().menuBorder();
    }

    private String text(String key, String... replacements) {
        return plugin.settings().message(key, replacements);
    }
}
