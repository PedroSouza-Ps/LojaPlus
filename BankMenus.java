package br.lojaplus;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Telas do banco (/pbanco): saldo, transferencia, poupanca, extrato e mais ricos. */
final class BankMenus {
    private static final int RANKING_SIZE = 10;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    private final LojaPlus plugin;
    private final MarketMenus menus;

    BankMenus(LojaPlus plugin, MarketMenus menus) {
        this.plugin = plugin;
        this.menus = menus;
    }

    void open(Player player) {
        if (!plugin.ownMoney()) {
            menus.tell(player, text("dinheiro-de-outro-plugin"));
            return;
        }
        plugin.creditInterest(player);
        Bank bank = plugin.bank();
        MarketMenus.Menu menu = menus.menu(45, text("titulo-banco"));
        MarketMenus.frame(menu, 5, plugin.settings().menuBorder());
        menu.put(13, MarketMenus.describe(MarketMenus.button(Material.SUNFLOWER,
                text("saldo", "%valor%", bank.format(bank.balance(player)))),
                text("banco-guardado", "%valor%", bank.format(bank.saved(player)))), null);
        menu.put(20, action(Material.PAPER, "banco-transferir", "banco-transferir-descricao"), () -> openPlayers(player, 0));
        menu.put(22, action(Material.BOOK, "banco-extrato", "banco-extrato-descricao"), () -> openStatement(player, 0));
        menu.put(24, action(Material.GOLD_INGOT, "banco-ricos", "banco-ricos-descricao"), () -> openRichest(player, 0));
        menu.put(30, MarketMenus.describe(MarketMenus.button(Material.CHEST, text("banco-guardar")), interestLine()),
                () -> openSave(player));
        menu.put(32, MarketMenus.describe(MarketMenus.button(Material.HOPPER, text("banco-retirar")),
                text("banco-guardado", "%valor%", bank.format(bank.saved(player)))), () -> openUnsave(player));
        if (plugin.settings().marketEnabled()) {
            menu.put(40, menus.backButton(), () -> menus.openHome(player));
        }
        menus.show(player, menu);
    }

    private String interestLine() {
        double percent = plugin.settings().interestPercent();
        return percent <= 0.0 ? text("banco-sem-rendimento") : text("banco-rendimento",
                "%porcentagem%", percent == Math.floor(percent) ? String.valueOf((long) percent) : String.valueOf(percent),
                "%maximo%", plugin.bank().format(plugin.settings().interestMaximum()));
    }

    // ---------------------------------------------------------------- transferir

    void openPlayers(Player player, int page) {
        List<Player> others = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            // canSee: nao revela alguem da equipe que esteja invisivel
            if (!online.getUniqueId().equals(player.getUniqueId()) && player.canSee(online)) {
                others.add(online);
            }
        }
        others.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        MarketMenus.Menu menu = menus.page(player, others, page, text("titulo-transferir"), border(), false, this::openPlayers,
                (target, current) -> {
            UUID id = target.getUniqueId();
            String name = target.getName();
            return new MarketMenus.Icon(MarketMenus.head(id, text("menu-loja-nome", "%jogador%", name)),
                    () -> openTransfer(player, id, name));
        });
        if (others.isEmpty()) {
            menu.put(22, MarketMenus.button(Material.PAPER, text("banco-ninguem")), null);
        }
        menu.put(49, menus.backButton(), () -> open(player));
        menus.show(player, menu);
    }

    private void openTransfer(Player player, UUID target, String name) {
        Bank bank = plugin.bank();
        openAmount(player, bank.balance(player), text("titulo-transferir-para", "%jogador%", name),
                MarketMenus.head(target, text("menu-loja-nome", "%jogador%", name)), () -> openPlayers(player, 0),
                amount -> plugin.pay(player, Bukkit.getOfflinePlayer(target), name, amount));
    }

    // ---------------------------------------------------------------- poupanca

    private void openSave(Player player) {
        openAmount(player, plugin.bank().balance(player), text("titulo-guardar"),
                MarketMenus.button(Material.CHEST, text("banco-guardar")), () -> open(player),
                amount -> plugin.moveSavings(player, amount, true));
    }

    private void openUnsave(Player player) {
        openAmount(player, plugin.bank().saved(player), text("titulo-retirar"),
                MarketMenus.button(Material.HOPPER, text("banco-retirar")), () -> open(player),
                amount -> plugin.moveSavings(player, amount, false));
    }

    private interface Operation {
        /** Faz a operacao e devolve a mensagem para o jogador. */
        String run(double amount);
    }

    private void openAmount(Player player, double available, String title, ItemStack icon, Runnable back, Operation operation) {
        Bank bank = plugin.bank();
        double smallest = bank.isDecimal() ? 0.01 : 1.0;
        if (available < smallest) {
            menus.tell(player, text("banco-sem-dinheiro"));
            back.run();
            return;
        }
        new AmountMenu(plugin, menus, player, bank)
                .texts(title, text("banco-quanto", "%valor%", bank.format(available)))
                .icon(icon, value -> text("menu-total", "%total%", bank.format(value)))
                .range(Math.min(10.0, available), smallest, available)
                .withEverythingButton()
                .open(back, amount -> {
                    menus.tell(player, operation.run(amount));
                    open(player);
                });
    }

    // ---------------------------------------------------------------- consultas

    private void openStatement(Player player, int page) {
        Bank bank = plugin.bank();
        List<Bank.Entry> entries = bank.statement(player);
        MarketMenus.Menu menu = menus.page(player, entries, page, text("titulo-extrato"), border(), false, this::openStatement,
                (entry, current) -> {
            boolean gain = entry.cents >= 0;
            String amount = text(gain ? "preco-mais" : "preco-menos", "%valor%", bank.format(Math.abs(entry.cents) / 100.0));
            String date = DATE.format(Instant.ofEpochMilli(entry.time).atZone(plugin.settings().zone()));
            return new MarketMenus.Icon(MarketMenus.describe(MarketMenus.button(gain ? Material.LIME_DYE : Material.RED_DYE, amount),
                    entry.text, text("extrato-data", "%data%", date)), null);
        });
        if (entries.isEmpty()) {
            menu.put(22, MarketMenus.button(Material.PAPER, text("extrato-vazio")), null);
        }
        menu.put(49, menus.backButton(), () -> open(player));
        menus.show(player, menu);
    }

    private void openRichest(Player player, int page) {
        Bank bank = plugin.bank();
        List<Bank.Account> accounts = bank.richest(RANKING_SIZE);
        MarketMenus.Menu menu = menus.page(player, accounts, page, text("titulo-ricos"), border(), true, this::openRichest,
                (account, current) -> new MarketMenus.Icon(MarketMenus.head(account.owner, text("top-linha",
                        "%posicao%", String.valueOf(accounts.indexOf(account) + 1), "%jogador%", account.name,
                        "%valor%", bank.format(account.total() / 100.0))), null));
        menu.put(49, menus.backButton(), () -> open(player));
        menus.show(player, menu);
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
