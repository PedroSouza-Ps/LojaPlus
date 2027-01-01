package br.lojaplus;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Tela para escolher um valor em dinheiro: botoes de + e - no Java, campo de texto no Bedrock.
 * Usada no preco dos anuncios e no banco. Quem recebe o valor ainda confere se ele e permitido.
 */
final class AmountMenu {
    private final LojaPlus plugin;
    private final MarketMenus menus;
    private final Player player;
    private final Currency economy;

    private String title = "";
    private String question = "";
    private ItemStack icon;
    private DoubleFunction<String> line = String::valueOf;
    private double start;
    private double minimum;
    private double maximum;
    private boolean everythingButton;

    AmountMenu(LojaPlus plugin, MarketMenus menus, Player player, Currency economy) {
        this.plugin = plugin;
        this.menus = menus;
        this.player = player;
        this.economy = economy;
    }

    /** question e a pergunta do campo de texto do Bedrock. */
    AmountMenu texts(String title, String question) {
        this.title = title;
        this.question = question;
        return this;
    }

    /** O que aparece no meio; line descreve o valor escolhido ate agora. */
    AmountMenu icon(ItemStack icon, DoubleFunction<String> line) {
        this.icon = icon;
        this.line = line;
        return this;
    }

    AmountMenu range(double start, double minimum, double maximum) {
        this.minimum = economy.isDecimal() ? minimum : Math.ceil(minimum);
        this.maximum = economy.isDecimal() ? maximum : Math.floor(maximum);
        this.start = allowed(start);
        return this;
    }

    /** Botao que escolhe o maximo de uma vez. */
    AmountMenu withEverythingButton() {
        everythingButton = true;
        return this;
    }

    void open(Runnable back, DoubleConsumer confirm) {
        if (menus.usesForms(player)) {
            type(back, confirm);
        } else {
            click(back, confirm);
        }
    }

    /** O valor muda na mesma tela, sem reabrir, para o cursor nao sair do lugar. */
    private void click(Runnable back, DoubleConsumer confirm) {
        MarketMenus.Menu menu = menus.menu(45, title);
        MarketMenus.frame(menu, 5, plugin.settings().menuBorder());
        double[] value = {start};
        Runnable refresh = () -> menu.put(13, MarketMenus.describe(icon, line.apply(value[0])), null);
        refresh.run();
        int[] slots = {19, 20, 21, 23, 24, 25, 28, 34};
        double[] steps = {-100, -10, -1, 1, 10, 100, -1000, 1000};
        for (int i = 0; i < slots.length; i++) {
            double step = steps[i];
            String label = text(step > 0 ? "preco-mais" : "preco-menos", "%valor%", economy.format(Math.abs(step)));
            menu.put(slots[i], MarketMenus.button(step > 0 ? Material.LIME_DYE : Material.RED_DYE, label), () -> {
                // partindo do minimo (0,01), +10 vira 10, e nao 10,01
                boolean fromMinimum = step > 0 && value[0] < 1.0 && value[0] == minimum;
                value[0] = allowed((fromMinimum ? 0.0 : value[0]) + step);
                refresh.run();
            });
        }
        menu.put(30, MarketMenus.button(Material.ORANGE_DYE, text("preco-dividir")), () -> {
            value[0] = allowed(value[0] / 10.0);
            refresh.run();
        });
        menu.put(32, MarketMenus.button(Material.LIGHT_BLUE_DYE, text("preco-multiplicar")), () -> {
            value[0] = allowed(value[0] * 10.0);
            refresh.run();
        });
        if (everythingButton) {
            menu.put(31, MarketMenus.button(Material.HOPPER, text("valor-tudo", "%valor%", economy.format(maximum))), () -> {
                value[0] = maximum;
                refresh.run();
            });
        }
        menu.put(39, menus.backButton(), back);
        menu.put(41, MarketMenus.button(Material.EMERALD_BLOCK, text("preco-confirmar")), () -> confirm.accept(value[0]));
        menus.show(player, menu);
    }

    private void type(Runnable back, DoubleConsumer confirm) {
        String initial = start == Math.floor(start) ? String.valueOf((long) start) : String.valueOf(start);
        menus.askText(player, title, question, initial, typed -> {
            double value = Market.parsePrice(typed.trim(), economy.isDecimal());
            if (value < 0.0) {
                menus.tell(player, text("valor-invalido"));
                type(back, confirm);
            } else {
                confirm.accept(value);
            }
        }, back);
    }

    private double allowed(double value) {
        double rounded = economy.isDecimal() ? Market.cents(value) : Math.floor(Market.cents(value));
        return Math.max(minimum, Math.min(maximum, rounded));
    }

    private String text(String key, String... replacements) {
        return plugin.settings().message(key, replacements);
    }
}
