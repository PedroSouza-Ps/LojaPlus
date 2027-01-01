package br.lojaplus;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

/**
 * Telas: inicio (terra = servidor, pedra = jogadores) -> lista de lojas -> vitrine -> quantidade.
 * Tudo funciona com um toque simples, sem shift nem botao direito, por causa do Bedrock.
 */
final class MarketMenus implements Listener {
    /** Area util dentro da moldura: 4 linhas de 7. */
    private static final int ROWS = 4;
    private static final int COLUMNS = 7;
    private static final int PAGE_SIZE = ROWS * COLUMNS;
    /** So texturas cujo caminho no Bedrock e certo; os outros botoes ficam sem imagem. */
    private static final Map<Material, String> BEDROCK_IMAGES = new HashMap<>();

    static {
        BEDROCK_IMAGES.put(Material.DIRT, "textures/blocks/dirt.png");
        BEDROCK_IMAGES.put(Material.STONE, "textures/blocks/stone.png");
        BEDROCK_IMAGES.put(Material.DIAMOND, "textures/items/diamond.png");
        BEDROCK_IMAGES.put(Material.EMERALD, "textures/items/emerald.png");
        BEDROCK_IMAGES.put(Material.GOLD_INGOT, "textures/items/gold_ingot.png");
        BEDROCK_IMAGES.put(Material.IRON_INGOT, "textures/items/iron_ingot.png");
        BEDROCK_IMAGES.put(Material.COAL, "textures/items/coal.png");
        BEDROCK_IMAGES.put(Material.BONE, "textures/items/bone.png");
        BEDROCK_IMAGES.put(Material.WHEAT, "textures/items/wheat.png");
        BEDROCK_IMAGES.put(Material.ARROW, "textures/items/arrow.png");
    }

    private static final int[] QUANTITIES = {1, 8, 16, 32, 64};

    /** Identifica nossos inventarios e guarda o que cada slot faz. */
    static final class Menu implements InventoryHolder {
        final Map<Integer, Runnable> actions = new HashMap<>();
        final Set<Integer> decoration = new HashSet<>();
        final String title;
        final int size;
        /**
         * Mostra como bau mesmo no Bedrock: um formulario so tem texto, e o jogador precisa ver
         * encantamentos, desgaste etc. antes de comprar.
         */
        boolean chestOnly;
        Inventory inventory;

        Menu(int size, String title) {
            this.size = size;
            this.title = title;
            inventory = Bukkit.createInventory(this, size, title);
        }

        void put(int slot, ItemStack icon, Runnable action) {
            inventory.setItem(slot, icon);
            decoration.remove(slot);
            if (action != null) {
                actions.put(slot, action);
            }
        }

        void decorate(int slot, ItemStack icon) {
            put(slot, icon, null);
            decoration.add(slot);
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    /** Resultado de uma acao, mostrado dentro do proximo formulario: ele cobre o chat no Bedrock. */
    private static final class Notice {
        final String text;
        final long time = System.currentTimeMillis();

        Notice(String text) {
            this.text = text;
        }
    }

    private static final long NOTICE_MILLIS = 3000L;
    /** O Bedrock precisa de um instante para fechar um bau antes de mostrar um formulario. */
    private static final long CLOSE_TICKS = 6L;

    private final LojaPlus plugin;
    private final Market market;
    /** null sem o Floodgate: todos usam os menus de bau. */
    private FormSender forms;
    private final Map<UUID, Menu> open = new HashMap<>();
    private final Map<UUID, Notice> notices = new HashMap<>();

    MarketMenus(LojaPlus plugin, Market market, FormSender forms) {
        this.plugin = plugin;
        this.market = market;
        this.forms = forms;
    }

    // ---------------------------------------------------------------- telas

    /** Linha de cima: as tres areas. Linha de baixo: um atalho de cada uma. */
    void openHome(Player player) {
        Menu menu = new Menu(54, text("titulo-inicio"));
        frame(menu, 6, plugin.settings().menuBorder());
        if (plugin.ownMoney() && player.hasPermission("lojaplus.dinheiro")) {
            Bank bank = plugin.bank();
            String balance = text("saldo", "%valor%", bank.format(bank.balance(player)));
            menu.put(13, describe(head(player.getUniqueId(), text("inicio-perfil")), balance,
                    text("banco-guardado", "%valor%", bank.format(bank.saved(player)))), null);
            menu.put(22, describe(button(Material.GOLD_BLOCK, text("banco-abrir")), balance, text("banco-abrir-descricao")),
                    () -> plugin.bankMenus().open(player));
            menu.put(31, describe(button(Material.PAPER, text("banco-transferir")), text("banco-transferir-descricao")),
                    () -> plugin.bankMenus().openPlayers(player, 0));
        } else if (balanceIcon(player) != null) {
            menu.put(22, balanceIcon(player), null);
        }
        menu.put(20, describe(button(Material.DIRT, text("menu-servidor-nome")), text("menu-servidor-descricao")), () -> {
            if (plugin.usesOwnServerShop()) {
                plugin.openServerShop(player);
                return;
            }
            close(player);
            // Pequena espera: no Bedrock, um formulario enviado com outro menu ainda aberto pode nao aparecer.
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.openServerShop(player), 4L);
        });
        if (plugin.usesOwnServerShop() && player.hasPermission("lojaplus.vender")) {
            menu.put(29, describe(button(Material.EMERALD, text("inicio-vender")), text("menu-vender-descricao")),
                    () -> plugin.serverMenus().openSell(player, 0));
        }
        menu.put(24, describe(button(Material.STONE, text("menu-jogadores-nome")),
                text("menu-jogadores-descricao", "%quantidade%", String.valueOf(market.openShops().size()))),
                () -> openList(player, 0));
        putOwnShop(player, menu, 33);
        show(player, menu);
    }

    private void putOwnShop(Player player, Menu menu, int slot) {
        if (player.hasPermission("lojaplus.mercado.vender")) {
            menu.put(slot, describe(button(Material.CHEST, text("minha-abrir")), text("minha-abrir-descricao")),
                    () -> plugin.ownerMenus().openShop(player, 0));
        }
    }

    void openList(Player player, int page) {
        List<PlayerShop> shops = market.openShops();
        Menu menu = page(player, shops, page, text("titulo-lojas"), plugin.settings().menuBorder(), true, this::openList, (shop, current) -> {
            long offers = shop.offers.values().stream().filter(offer -> offer.stock > 0).count();
            ItemStack head = describe(head(shop.owner, text("menu-loja-nome", "%jogador%", shop.ownerName)),
                    text("menu-loja-itens", "%quantidade%", String.valueOf(offers)));
            return new Icon(head, () -> openShop(player, shop.owner, 0));
        });
        if (shops.isEmpty()) {
            menu.put(22, button(Material.PAPER, text("nenhuma-loja")), null);
        }
        menu.put(49, backButton(), () -> openHome(player));
        putOwnShop(player, menu, 51);
        show(player, menu);
    }

    void openShop(Player player, UUID owner, int page) {
        boolean own = player.getUniqueId().equals(owner);
        PlayerShop shop = own ? market.shopOf(owner) : market.publicShopOf(owner);
        Currency economy = market.economy();
        if (shop == null || economy == null) {
            tell(player, text(shop == null ? "loja-nao-encontrada" : "sem-moeda"));
            return;
        }
        List<PlayerShop.Offer> offers = new ArrayList<>(shop.offers.values());
        if (!own) {
            offers.removeIf(offer -> offer.stock < 1); // o dono ve tambem o que esgotou
        }
        Menu menu = page(player, offers, page, text("titulo-vitrine", "%jogador%", shop.ownerName),
                plugin.settings().menuBorder(), false,
                (viewer, next) -> openShop(viewer, owner, next), (offer, current) -> {
            ItemStack icon = describe(offer.item,
                    text("menu-preco", "%preco%", economy.format(offer.price)),
                    text("menu-estoque", "%estoque%", String.valueOf(offer.stock)),
                    text(own ? "minha-editar" : "menu-comprar"));
            return new Icon(icon, () -> {
                if (own) {
                    plugin.ownerMenus().openOffer(player, offer.id, current);
                } else {
                    openQuantity(player, owner, offer.id, current);
                }
            });
        });
        menu.chestOnly = offers.stream().anyMatch(offer -> offer.item.hasItemMeta());
        menu.put(49, backButton(), () -> openList(player, 0));
        show(player, menu);
    }

    private void openQuantity(Player player, UUID owner, int offerId, int shopPage) {
        PlayerShop shop = market.publicShopOf(owner);
        PlayerShop.Offer offer = shop == null ? null : shop.offers.get(offerId);
        Currency economy = market.economy();
        if (offer == null || offer.stock < 1 || economy == null) {
            tell(player, text("sem-estoque"));
            openShop(player, owner, shopPage);
            return;
        }
        double shownPrice = offer.price;
        Menu menu = new Menu(27, text("titulo-quantidade"));
        frame(menu, 3, plugin.settings().menuBorder());
        menu.chestOnly = offer.item.hasItemMeta();
        menu.put(4, describe(offer.item, text("menu-preco", "%preco%", economy.format(offer.price)),
                text("menu-estoque", "%estoque%", String.valueOf(offer.stock))), null);
        int slot = 11;
        for (int quantity : QUANTITIES) {
            if (quantity <= offer.stock) {
                ItemStack icon = describe(offer.item,
                        text("menu-comprar-quantidade", "%quantidade%", String.valueOf(quantity)),
                        text("menu-total", "%total%", economy.format(Market.cents(offer.price * quantity))));
                icon.setAmount(Math.min(quantity, offer.item.getMaxStackSize()));
                menu.put(slot, icon, () -> {
                    tell(player, market.buy(player, owner, offerId, quantity, shownPrice));
                    PlayerShop current = market.publicShopOf(owner);
                    PlayerShop.Offer now = current == null ? null : current.offers.get(offerId);
                    if (now != null && now.stock > 0) {
                        openQuantity(player, owner, offerId, shopPage);
                    } else {
                        openShop(player, owner, shopPage);
                    }
                });
            }
            slot++;
        }
        menu.put(22, backButton(), () -> openShop(player, owner, shopPage));
        show(player, menu);
    }

    // ---------------------------------------------------------------- montagem

    static final class Icon {
        final ItemStack item;
        final Runnable action;

        Icon(ItemStack item, Runnable action) {
            this.item = item;
            this.action = action;
        }
    }

    interface PageOpener {
        void open(Player player, int page);
    }

    /** Pagina com moldura. centered: poucos itens ficam centralizados, em vez de no canto. */
    <T> Menu page(Player player, List<T> entries, int wanted, String title, Material border, boolean centered,
                  PageOpener opener, BiFunction<T, Integer, Icon> toIcon) {
        int last = Math.max(0, (entries.size() - 1) / PAGE_SIZE);
        int page = Math.max(0, Math.min(wanted, last));
        Menu menu = new Menu(54, last == 0 ? title : title + text("titulo-pagina",
                "%pagina%", String.valueOf(page + 1), "%total%", String.valueOf(last + 1)));
        frame(menu, 6, border);
        int first = page * PAGE_SIZE;
        int count = Math.min(entries.size(), first + PAGE_SIZE) - first;
        int[] slots = centered ? centeredSlots(count) : null;
        for (int i = 0; i < count; i++) {
            Icon icon = toIcon.apply(entries.get(first + i), page);
            menu.put(centered ? slots[i] : 10 + i / COLUMNS * 9 + i % COLUMNS, icon.item, icon.action);
        }
        if (page > 0) {
            menu.put(45, button(Material.ARROW, text("menu-anterior")), () -> opener.open(player, page - 1));
        }
        if (page < last) {
            menu.put(53, button(Material.ARROW, text("menu-proxima")), () -> opener.open(player, page + 1));
        }
        return menu;
    }

    /** Vidro em volta do menu. O nome vazio evita uma caixa de texto ao passar o mouse. */
    static void frame(Menu menu, int rows, Material border) {
        ItemStack pane = button(border, " ");
        for (int slot = 0; slot < rows * 9; slot++) {
            int column = slot % 9;
            if (slot < 9 || slot >= (rows - 1) * 9 || column == 0 || column == 8) {
                menu.decorate(slot, pane);
            }
        }
    }

    /**
     * Distribui os itens em linhas parecidas e centralizadas: 15 viram 5 + 5 + 5, e nao 7 + 7 + 1.
     * Linhas com quantidade par deixam a coluna do meio vazia, para ficarem simetricas.
     */
    static int[] centeredSlots(int count) {
        int rows = (count + COLUMNS - 1) / COLUMNS;
        int[] slots = new int[count];
        int next = 0;
        for (int row = 0; row < rows; row++) {
            int inRow = count / rows + (row < count % rows ? 1 : 0);
            int firstRow = 1 + (ROWS - rows) / 2;
            for (int i = 0; i < inRow; i++) {
                int column = 4 - inRow / 2 + i;
                if (inRow % 2 == 0 && column >= 4) {
                    column++;
                }
                slots[next++] = (firstRow + row) * 9 + column;
            }
        }
        return slots;
    }

    ItemStack backButton() {
        return button(Material.OAK_DOOR, text("menu-voltar"));
    }

    /** null se nao ha nenhuma moeda. */
    ItemStack balanceIcon(Player player) {
        Currency economy = market.economy();
        return economy == null ? null
                : button(Material.SUNFLOWER, text("saldo", "%valor%", economy.format(economy.balance(player))));
    }

    /** Copia do item com linhas extras na descricao. O item guardado na loja nao muda. */
    static ItemStack describe(ItemStack item, String... lines) {
        ItemStack icon = item.clone();
        ItemMeta meta = icon.getItemMeta();
        List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        lore.addAll(Arrays.asList(lines));
        meta.setLore(lore);
        icon.setItemMeta(meta);
        return icon;
    }

    static ItemStack rename(ItemStack item, String name) {
        ItemStack icon = item.clone();
        ItemMeta meta = icon.getItemMeta();
        meta.setDisplayName(name);
        icon.setItemMeta(meta);
        return icon;
    }

    static ItemStack button(Material material, String name) {
        return rename(new ItemStack(material), name);
    }

    static ItemStack head(UUID owner, String name) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = head.getItemMeta();
        if (meta instanceof SkullMeta) {
            ((SkullMeta) meta).setOwningPlayer(Bukkit.getOfflinePlayer(owner));
        }
        meta.setDisplayName(name);
        head.setItemMeta(meta);
        return head;
    }

    Menu menu(int size, String title) {
        return new Menu(size, title);
    }

    // ---------------------------------------------------------------- mostrar

    boolean usesForms(Player player) {
        return forms != null && plugin.settings().bedrockForms() && forms.isBedrock(player.getUniqueId());
    }

    /** Mensagem no chat e, no Bedrock, tambem no proximo formulario. */
    void tell(Player player, String message) {
        player.sendMessage(message);
        if (usesForms(player)) {
            notices.put(player.getUniqueId(), new Notice(message));
        }
    }

    private String takeNotice(Player player) {
        Notice notice = notices.remove(player.getUniqueId());
        return notice == null || System.currentTimeMillis() - notice.time > NOTICE_MILLIS ? "" : notice.text + "\n\n";
    }

    void show(Player player, Menu menu) {
        if (!menu.chestOnly && usesForms(player)) {
            whenChestCloses(player, menu, () -> sendForm(player, menu));
        } else {
            player.openInventory(menu.inventory); // dispara o fechamento do menu anterior
            open.put(player.getUniqueId(), menu);
        }
    }

    void close(Player player) {
        open.remove(player.getUniqueId());
        player.closeInventory();
    }

    /** Fecha o nosso bau, se houver um aberto, e so entao mostra o formulario. */
    private void whenChestCloses(Player player, Menu next, Runnable send) {
        Menu previous = open.get(player.getUniqueId());
        boolean chestOpen = previous != null && previous.chestOnly;
        if (chestOpen) {
            player.closeInventory();
        }
        open.put(player.getUniqueId(), next);
        if (chestOpen) {
            Bukkit.getScheduler().runTaskLater(plugin, send, CLOSE_TICKS);
        } else {
            send.run();
        }
    }

    /** Transforma um menu em formulario: o que tem acao vira botao, o que so informa vira texto. */
    private void sendForm(Player player, Menu menu) {
        UUID id = player.getUniqueId();
        if (open.get(id) != menu) {
            return;
        }
        StringBuilder content = new StringBuilder(takeNotice(player));
        List<FormSender.Button> buttons = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (int slot = 0; slot < menu.size; slot++) {
            ItemStack icon = menu.inventory.getItem(slot);
            if (icon == null || icon.getType() == Material.AIR || menu.decoration.contains(slot)) {
                continue;
            }
            List<String> lore = new ArrayList<>();
            if (icon.hasItemMeta() && icon.getItemMeta().hasLore()) {
                lore.addAll(icon.getItemMeta().getLore());
            }
            Runnable action = menu.actions.get(slot);
            if (action == null) {
                content.append(Items.titleOf(icon)).append('\n');
                lore.forEach(line -> content.append(line).append('\n'));
                continue;
            }
            lore.removeAll(clickHints());
            // Os botoes do Bedrock sao claros: as cores do bau ficariam ilegiveis neles.
            String text = ChatColor.stripColor(Items.titleOf(icon) + (lore.isEmpty() ? "" : "\n" + String.join(" | ", lore)));
            buttons.add(new FormSender.Button(text, BEDROCK_IMAGES.get(icon.getType())));
            actions.add(action);
        }
        // Cada formulario enviado aceita uma resposta so: uma repetida (lag) nao pode comprar de novo.
        AtomicBoolean answered = new AtomicBoolean();
        try {
            forms.buttons(player, ChatColor.stripColor(menu.title), content.toString(), buttons,
                    button -> {
                        if (answered.compareAndSet(false, true)) {
                            onFormClick(player, menu, actions, button);
                        }
                    }, () -> onFormClose(id, menu));
        } catch (LinkageError e) {
            formsFailed(e);
            player.openInventory(menu.inventory);
        }
    }

    /** Floodgate de versao incompativel: volta para os baus, que funcionam em qualquer versao. */
    private void formsFailed(LinkageError error) {
        forms = null;
        plugin.getLogger().log(Level.WARNING, "Esta versao do Floodgate nao tem os formularios esperados."
                + " Atualize-o; ate la, o Bedrock usa os menus de bau.", error);
    }

    private void onFormClick(Player player, Menu menu, List<Runnable> actions, int button) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (open.get(player.getUniqueId()) != menu || button < 0 || button >= actions.size()) {
                return;
            }
            actions.get(button).run();
            // Um formulario some ao ser clicado; se a acao nao trocou de tela, mostra o mesmo de novo.
            if (open.get(player.getUniqueId()) == menu) {
                sendForm(player, menu);
            }
        });
    }

    private void onFormClose(UUID id, Menu menu) {
        Bukkit.getScheduler().runTask(plugin, () -> open.remove(id, menu));
    }

    /** Campo de texto do Bedrock. So use se usesForms. */
    void askText(Player player, String title, String label, String initial, Consumer<String> answered, Runnable closed) {
        Menu token = new Menu(9, title); // so marca que esta pergunta e a tela atual
        UUID id = player.getUniqueId();
        whenChestCloses(player, token, () -> {
            if (open.get(id) != token) {
                return;
            }
            try {
                forms.input(player, ChatColor.stripColor(title), takeNotice(player) + label, initial,
                        text -> afterInput(id, token, () -> answered.accept(text)), () -> afterInput(id, token, closed));
            } catch (LinkageError e) {
                formsFailed(e);
                close(player);
            }
        });
    }

    private void afterInput(UUID id, Menu token, Runnable next) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (open.remove(id, token)) {
                next.run();
            }
        });
    }

    /** Linhas como "Clique para abrir", que nao fazem sentido em um botao. */
    private List<String> clickHints() {
        List<String> hints = new ArrayList<>();
        for (String key : Arrays.asList("menu-secao-abrir", "menu-comprar", "menu-clique-vender", "minha-editar", "minha-escolher")) {
            hints.add(text(key));
        }
        return hints;
    }

    /** Sem isso, um menu aberto durante o desligamento viraria um bau com itens de verdade. */
    void closeAll() {
        Collection<UUID> viewers = new ArrayList<>(open.keySet());
        for (UUID id : viewers) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                player.closeInventory();
            }
        }
        open.clear();
    }

    // ---------------------------------------------------------------- eventos

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof Menu)) {
            return;
        }
        event.setCancelled(true); // inclusive no inventario do jogador: nada entra nem sai do menu
        Menu menu = (Menu) holder;
        Runnable action = menu.actions.get(event.getRawSlot());
        if (action == null) {
            return;
        }
        UUID id = event.getWhoClicked().getUniqueId();
        // Abrir outro inventario durante o clique causa inconsistencias; esperamos 1 tick.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (open.get(id) == menu) { // ignora cliques em um menu que ja foi trocado ou fechado
                action.run();
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Menu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (holder instanceof Menu) {
            open.remove(event.getPlayer().getUniqueId(), holder);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.ownMoney()) {
            plugin.bank().onJoin(event.getPlayer());
            plugin.creditInterest(event.getPlayer());
        }
        market.onJoin(event.getPlayer());
    }

    private String text(String key, String... replacements) {
        return plugin.settings().message(key, replacements);
    }
}
