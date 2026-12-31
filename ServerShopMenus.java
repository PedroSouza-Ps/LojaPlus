package br.lojaplus;

import java.util.List;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Telas da loja do servidor: secoes -> itens -> comprar/vender, e a tela de venda (/pvender). */
final class ServerShopMenus {
    private static final int[] QUANTITIES = {1, 8, 16, 32, 64};

    private final LojaPlus plugin;
    private final ServerShop shop;
    private final MarketMenus menus;

    ServerShopMenus(LojaPlus plugin, ServerShop shop, MarketMenus menus) {
        this.plugin = plugin;
        this.shop = shop;
        this.menus = menus;
    }

    void openSections(Player player, int page) {
        List<ServerShop.Section> sections = shop.sections();
        MarketMenus.Menu menu = menus.page(player, sections, page, text("titulo-servidor"),
                plugin.settings().menuBorder(), true, this::openSections, (section, current) -> new MarketMenus.Icon(
                        MarketMenus.describe(MarketMenus.rename(section.icon, plugin.settings().color(section.name)),
                                text("menu-secao-itens", "%quantidade%", String.valueOf(section.activeProducts().size())),
                                text("menu-secao-abrir")),
                        () -> openSection(player, section.id, 0)));
        if (sections.isEmpty()) {
            menu.put(22, MarketMenus.button(Material.PAPER, text("servidor-vazia")), null);
        }
        putSellAndBalance(player, menu);
        if (plugin.settings().marketEnabled()) {
            menu.put(49, menus.backButton(), () -> menus.openHome(player));
        }
        menus.show(player, menu);
    }

    private void putSellAndBalance(Player player, MarketMenus.Menu menu) {
        menu.put(47, MarketMenus.describe(MarketMenus.button(Material.GOLD_INGOT, text("menu-vender")),
                text("menu-vender-descricao")), () -> openSell(player, 0));
        ItemStack balance = menus.balanceIcon(player);
        if (balance != null) {
            menu.put(51, balance, null);
        }
    }

    void openSection(Player player, String sectionId, int page) {
        ServerShop.Section section = shop.section(sectionId);
        Currency economy = plugin.economy();
        if (section == null || !section.active || economy == null) {
            menus.tell(player, text(economy == null ? "sem-moeda" : "editar-secao-desconhecida"));
            return;
        }
        MarketMenus.Menu menu = menus.page(player, section.activeProducts(), page,
                plugin.settings().color(section.name), section.border == null ? plugin.settings().menuBorder() : section.border, false, (viewer, next) -> openSection(viewer, section.id, next),
                (product, current) -> new MarketMenus.Icon(MarketMenus.describe(product.item,
                        priceLine(player, product, economy, true), priceLine(player, product, economy, false)),
                        () -> openProduct(player, product, current)));
        menu.chestOnly = section.activeProducts().stream().anyMatch(product -> product.item.hasItemMeta());
        if (section.activeProducts().isEmpty()) {
            menu.put(22, MarketMenus.button(Material.PAPER, text("menu-secao-vazia")), null);
        }
        putSellAndBalance(player, menu);
        menu.put(49, back(), () -> openSections(player, 0));
        menus.show(player, menu);
    }

    private String priceLine(Player player, ServerShop.Product product, Currency economy, boolean buying) {
        boolean available = (buying ? product.buyPrice : product.sellPrice) > 0.0;
        double price = buying ? shop.buyPrice(player, product) : shop.sellPrice(player, product);
        return text(buying ? "menu-preco-compra" : "menu-preco-venda",
                "%preco%", available ? economy.format(price) : text("menu-indisponivel"));
    }

    private void openProduct(Player player, ServerShop.Product product, int page) {
        Currency economy = plugin.economy();
        if (economy == null) {
            menus.tell(player, text("sem-moeda"));
            return;
        }
        MarketMenus.Menu menu = menus.menu(45, text("titulo-quantidade"));
        MarketMenus.frame(menu, 5, plugin.settings().menuBorder());
        menu.chestOnly = product.item.hasItemMeta();
        menu.put(4, MarketMenus.describe(product.item, priceLine(player, product, economy, true),
                priceLine(player, product, economy, false)), null);
        if (product.buyPrice > 0.0) {
            menu.decorate(10, MarketMenus.button(Material.EMERALD, text("menu-comprar-titulo")));
            for (int i = 0; i < QUANTITIES.length; i++) {
                int quantity = QUANTITIES[i];
                double total = ServerShop.roundUp(shop.buyPrice(player, product) * quantity, economy.isDecimal());
                menu.put(11 + i, quantityIcon(product, quantity, "menu-comprar-quantidade", economy.format(total)),
                        () -> finish(player, shop.buy(player, product, quantity), product, page));
            }
        }
        if (product.sellPrice > 0.0) {
            menu.decorate(28, MarketMenus.button(Material.GOLD_INGOT, text("menu-vender-titulo")));
            for (int i = 0; i < QUANTITIES.length; i++) {
                int quantity = QUANTITIES[i];
                double total = ServerShop.roundDown(shop.sellPrice(player, product) * quantity, economy.isDecimal());
                menu.put(29 + i, quantityIcon(product, quantity, "menu-vender-quantidade", economy.format(total)),
                        () -> finish(player, shop.sell(player, product, quantity), product, page));
            }
            menu.put(34, MarketMenus.button(Material.HOPPER, text("menu-vender-tudo-deste")),
                    () -> finish(player, shop.sell(player, product, 0), product, page));
        }
        menu.put(40, back(), () -> openSection(player, product.sectionId, page));
        menus.show(player, menu);
    }

    /** Mostra o resultado. Se a loja foi editada nesse meio-tempo, volta para a secao com os precos novos. */
    private void finish(Player player, String result, ServerShop.Product product, int page) {
        menus.tell(player, result);
        ServerShop.Section section = shop.section(product.sectionId);
        if (section == null) {
            openSections(player, 0);
        } else if (section.products.get(product.id) != product) {
            openSection(player, section.id, page);
        }
    }

    private ItemStack quantityIcon(ServerShop.Product product, int quantity, String key, String total) {
        ItemStack icon = MarketMenus.describe(product.item, text(key, "%quantidade%", String.valueOf(quantity)),
                text("menu-total", "%total%", total));
        icon.setAmount(Math.min(quantity, product.item.getMaxStackSize()));
        return icon;
    }

    /** Os itens continuam no inventario ate a venda: fechar a tela ou cair do servidor nao perde nada. */
    void openSell(Player player, int page) {
        Currency economy = plugin.economy();
        if (economy == null) {
            menus.tell(player, text("sem-moeda"));
            return;
        }
        List<ServerShop.SaleLine> lines = shop.saleLines(player);
        MarketMenus.Menu menu = menus.page(player, lines, page, text("titulo-vender"),
                plugin.settings().menuBorder(), false, this::openSell, (line, current) -> {
            ItemStack icon = MarketMenus.describe(line.product.item,
                    text("menu-voce-tem", "%quantidade%", String.valueOf(line.amount)),
                    text("menu-total", "%total%", economy.format(ServerShop.roundDown(line.value, economy.isDecimal()))),
                    text("menu-clique-vender"));
            icon.setAmount(Math.min(line.amount, line.product.item.getMaxStackSize()));
            return new MarketMenus.Icon(icon, () -> {
                menus.tell(player, shop.sell(player, line.product, 0));
                openSell(player, current);
            });
        });
        menu.chestOnly = lines.stream().anyMatch(line -> line.product.item.hasItemMeta());
        if (lines.isEmpty()) {
            menu.put(22, MarketMenus.button(Material.PAPER, text("valor-vazio")), null);
        } else {
            menu.put(51, MarketMenus.describe(MarketMenus.button(Material.HOPPER, text("menu-vender-tudo")),
                    text("menu-total", "%total%", economy.format(ServerShop.total(lines, economy)))), () -> {
                menus.tell(player, shop.sellAll(player));
                openSell(player, 0);
            });
        }
        menu.put(49, back(), () -> openSections(player, 0));
        menus.show(player, menu);
    }

    private ItemStack back() {
        return menus.backButton();
    }

    private String text(String key, String... replacements) {
        return plugin.settings().message(key, replacements);
    }
}
