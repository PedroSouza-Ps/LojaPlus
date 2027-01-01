package br.lojaplus;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongUnaryOperator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/** Ponto de entrada: liga configuracao, limite diario, eventos e comandos. */
public final class LojaPlus extends JavaPlugin {
    private static final long SAVE_INTERVAL_TICKS = 20L * 60 * 5; // 5 minutos

    /** Cada um existe como /p<nome> e tambem como /p <nome>. */
    private static final List<String> COMMANDS = Arrays.asList("loja", "minhaloja", "criarloja", "additem", "listaritem",
            "reporitem", "removeitem", "removerloja", "recolher", "vender", "valorinv", "limitevenda", "banco", "saldo", "pagar", "top",
            "admin", "editar", "importar", "dinheiro", "economia", "lojaplus");
    private static final List<String> MONEY_ACTIONS = Arrays.asList("dar", "tirar", "definir", "nome", "inicial", "formato", "ver", "modo");
    private static final List<String> MONEY_MODES = Arrays.asList("auto", "proprio", "vault");
    private static final List<String> EDIT_ACTIONS =
            Arrays.asList("criarsecao", "removersecao", "additem", "preco", "desativar", "ativar",
                    "desativados", "removeitem", "reajustar");

    private static final List<String> ADMIN_ACTIONS =
            Arrays.asList("ver", "removeitem", "removerloja", "bloquear", "desbloquear");

    private Settings settings;
    private DailyLimit dailyLimit;
    private Market market;
    private MarketMenus menus;
    private OwnerMenus ownerMenus;
    private BankMenus bankMenus;
    private ServerShop serverShop;
    private ServerShopMenus serverMenus;
    private Bank bank;
    /** true quando o dinheiro usado e o do proprio LojaPlus. Decidido so ao ligar o servidor. */
    private boolean ownMoney;
    /** false antes de carregar os saldos e depois de desligar. */
    private boolean moneyReady;
    private final History history = new History(this);

    /**
     * O Bukkit chama onLoad de todos os plugins antes de ligar o primeiro. Registrar o dinheiro aqui
     * faz com que ele ja exista quando os outros plugins o procurarem, em qualquer ordem.
     */
    @Override
    public void onLoad() {
        loadMoney();
        if (settings.moneyMode().equalsIgnoreCase("proprio")) {
            useOwnMoney();
        }
    }

    private void loadMoney() {
        saveDefaultConfig();
        settings = new Settings(getConfig(), getLogger());
        bank = new Bank(this);
        bank.load();
        moneyReady = true;
    }

    @Override
    public void onEnable() {
        dailyLimit = new DailyLimit(settings.zone());
        try {
            dailyLimit.load(dataFile());
        } catch (IOException | IllegalArgumentException e) {
            getLogger().log(Level.WARNING, "Nao foi possivel ler dados.properties; o limite comeca do zero.", e);
        }
        market = new Market(this);
        market.load();
        FormSender forms = null;
        if (getServer().getPluginManager().isPluginEnabled("floodgate")) {
            forms = new BedrockForms();
            getLogger().info("Floodgate encontrado: jogadores do Bedrock usam formularios nativos.");
        }
        menus = new MarketMenus(this, market, forms);
        getServer().getPluginManager().registerEvents(menus, this);
        ownerMenus = new OwnerMenus(this, market, menus);
        bankMenus = new BankMenus(this, menus);
        serverShop = new ServerShop(this);
        serverShop.load();
        serverMenus = new ServerShopMenus(this, serverShop, menus);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new Placeholders(this).register();
            getLogger().info("PlaceholderAPI encontrado: %lojaplus_saldo% e outros ja funcionam.");
        }
        // Depois que todos os plugins ligarem: o de dinheiro pode vir depois do nosso.
        getServer().getScheduler().runTask(this, this::chooseMoney);
        getServer().getScheduler().runTaskTimer(this, this::saveData, SAVE_INTERVAL_TICKS, SAVE_INTERVAL_TICKS);
    }

    private void useOwnMoney() {
        ownMoney = true;
        if (getServer().getPluginManager().getPlugin("Vault") != null) { // em onLoad ele ainda nao esta ligado
            VaultProvider.register(this, bank);
        }
        getLogger().info("Usando o dinheiro proprio do LojaPlus.");
    }

    private void chooseMoney() {
        boolean vault = getServer().getPluginManager().isPluginEnabled("Vault");
        if (ownMoney) {
            if (vault) {
                VaultProvider.keepFirst(this, bank);
            }
            return;
        }
        if (market.externalEconomy() != null) {
            getLogger().info("Usando o dinheiro de outro plugin. Para usar o do LojaPlus: dinheiro.modo: proprio");
        } else if (settings.moneyMode().equalsIgnoreCase("auto")) {
            useOwnMoney();
            if (vault) {
                getLogger().info("Se algum plugin nao encontrar o dinheiro do LojaPlus: /pdinheiro modo proprio");
            }
        }
        if (market.economy() == null) {
            getLogger().warning("Nenhuma moeda encontrada, ninguem vai conseguir comprar nem vender."
                    + " Confira dinheiro.modo no config.yml.");
        }
    }

    @Override
    public void onDisable() {
        moneyReady = false;
        if (menus != null) {
            menus.closeAll();
        }
        if (dailyLimit != null) {
            saveData();
        }
    }

    Settings settings() {
        return settings;
    }

    Currency economy() {
        return market.economy();
    }

    OwnerMenus ownerMenus() {
        return ownerMenus;
    }

    ServerShopMenus serverMenus() {
        return serverMenus;
    }

    BankMenus bankMenus() {
        return bankMenus;
    }

    Bank bank() {
        return bank;
    }

    boolean moneyReady() {
        return moneyReady;
    }

    boolean ownMoney() {
        return ownMoney;
    }

    History history() {
        return history;
    }

    DailyLimit dailyLimit() {
        return dailyLimit;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("p")) {
            runSubcommand(sender, args);
            return true;
        }
        name = name.substring(1); // pcriarloja -> criarloja
        if (name.equals("lojaplus")) {
            if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                settings = new Settings(getConfig(), getLogger());
                dailyLimit.setZone(settings.zone());
                sender.sendMessage(settings.message(serverShop.load() ? "recarregado" : "recarregado-com-erro"));
                return true;
            }
            return false; // o Bukkit mostra o "usage" do plugin.yml
        }
        if (name.equals("admin")) {
            return adminCommand(sender, args);
        }
        if (name.equals("importar")) {
            return importCommand(sender, args);
        }
        if (name.equals("dinheiro")) {
            return moneyAdminCommand(sender, args);
        }
        if (name.equals("economia")) {
            economyCommand(sender, args);
            return true;
        }
        if (name.equals("banco") && args.length > 0) {
            interestCommand(sender, args);
            return true;
        }
        if (name.equals("limitevenda") && args.length > 0) {
            limitAdminCommand(sender, args);
            return true;
        }
        if (name.equals("top")) {
            showRichest(sender);
            return true;
        }
        if (name.equals("editar")) {
            return editCommand(sender, args);
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage(settings.message("so-jogador"));
            return true;
        }
        Player player = (Player) sender;
        switch (name) {
            case "vender":
                if (!usesOwnServerShop()) {
                    player.sendMessage(settings.message("loja-propria-desligada"));
                    return true;
                }
                return sellCommand(player, args);
            case "valorinv":
                if (usesOwnServerShop()) {
                    showInventoryValue(player);
                } else {
                    player.sendMessage(settings.message("loja-propria-desligada"));
                }
                return true;
            case "limitevenda":
                showLimits(player);
                return true;
            case "banco":
                bankMenus.open(player);
                return true;
            case "saldo":
                return showBalance(player, args);
            case "pagar":
                return payCommand(player, args);
            case "recolher": // funciona mesmo com a loja fechada, bloqueada ou o mercado desligado
                player.sendMessage(market.collect(player));
                return true;
            case "loja":
                openShopCommand(player, args);
                return true;
            default:
                if (!settings.marketEnabled()) {
                    player.sendMessage(settings.message("mercado-desativado"));
                    return true;
                }
                return ownerCommand(player, name, args);
        }
    }

    /** "/p additem 10 5" executa o mesmo comando que "/padditem 10 5", com a mesma permissao e o mesmo uso. */
    private void runSubcommand(CommandSender sender, String[] args) {
        String name = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (name.equals("reload")) {
            getCommand("plojaplus").execute(sender, "p lojaplus", args);
        } else if (COMMANDS.contains(name)) {
            getCommand("p" + name).execute(sender, "p " + name, Arrays.copyOfRange(args, 1, args.length));
        } else {
            showHelp(sender);
        }
    }

    private void showHelp(CommandSender sender) {
        sender.sendMessage(settings.message("ajuda-titulo"));
        for (String name : COMMANDS) {
            if (name.equals("vender") && !usesOwnServerShop()) {
                continue;
            }
            PluginCommand command = getCommand("p" + name);
            if (sender.hasPermission(command.getPermission())) {
                sender.sendMessage(settings.message("ajuda-linha",
                        "%uso%", command.getUsage().replace("<command>", "p" + name),
                        "%descricao%", command.getDescription()));
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        boolean root = command.getName().equalsIgnoreCase("p");
        if (command.getName().equalsIgnoreCase("padmin") && args.length == 1) {
            return startingWith(args[0], ADMIN_ACTIONS);
        }
        if (command.getName().equalsIgnoreCase("peditar")) {
            return completeEdit(args);
        }
        if (command.getName().equalsIgnoreCase("pimportar")) {
            return args.length == 1 ? startingWith(args[0], Arrays.asList("padrao", "economyshopgui", "dinheiro")) : new ArrayList<>();
        }
        if (command.getName().equalsIgnoreCase("pdinheiro") && args.length == 1) {
            return startingWith(args[0], MONEY_ACTIONS);
        }
        if (command.getName().equalsIgnoreCase("pdinheiro") && args.length == 2 && args[0].equalsIgnoreCase("modo")) {
            return startingWith(args[1], MONEY_MODES);
        }
        if (command.getName().equalsIgnoreCase("pbanco")) {
            return args.length == 1 && sender.hasPermission("lojaplus.admin")
                    ? startingWith(args[0], Arrays.asList("rendimento")) : new ArrayList<>();
        }
        if (command.getName().equalsIgnoreCase("peconomia")) {
            return args.length == 1 ? startingWith(args[0], Arrays.asList("dar", "aumentar", "diminuir"))
                    : args.length == 3 ? startingWith(args[2], Arrays.asList("confirmar")) : new ArrayList<>();
        }
        if (command.getName().equalsIgnoreCase("plimitevenda") && args.length == 1) {
            return sender.hasPermission("lojaplus.admin")
                    ? startingWith(args[0], Arrays.asList("ativar", "desativar", "definir")) : new ArrayList<>();
        }
        if (command.getName().equalsIgnoreCase("pvender") && args.length == 1) {
            return startingWith(args[0], Arrays.asList("tudo", "mao"));
        }
        if (root && args.length == 2 && args[0].equalsIgnoreCase("admin")
                && sender.hasPermission(getCommand("padmin").getPermission())) {
            return startingWith(args[1], ADMIN_ACTIONS);
        }
        if (!root || args.length != 1) {
            return null; // null = o Bukkit sugere nomes de jogadores
        }
        List<String> allowed = new ArrayList<>(COMMANDS);
        allowed.removeIf(name -> !sender.hasPermission(getCommand("p" + name).getPermission()));
        return startingWith(args[0], allowed);
    }

    /** Sugere acoes, depois secoes e depois os itens da secao. */
    private List<String> completeEdit(String[] args) {
        if (args.length == 1) {
            return startingWith(args[0], EDIT_ACTIONS);
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        List<String> options = new ArrayList<>();
        if (args.length == 2 && EDIT_ACTIONS.contains(action) && !action.equals("criarsecao") && !action.equals("desativados")) {
            serverShop.allSections().forEach(section -> options.add(section.id));
            if (action.equals("reajustar")) {
                options.add("tudo");
            }
        } else if (args.length == 3 && Arrays.asList("preco", "desativar", "ativar", "removeitem").contains(action)) {
            ServerShop.Section section = serverShop.section(args[1]);
            if (section != null) {
                // ao ativar, so interessam os desativados, e vice-versa
                section.products.values().stream()
                        .filter(product -> action.equals("ativar") ? !product.active : product.active || !action.equals("desativar"))
                        .forEach(product -> options.add(product.id.toLowerCase(Locale.ROOT)));
            }
        }
        return startingWith(args[args.length - 1], options);
    }

    private static List<String> startingWith(String typed, List<String> options) {
        List<String> matches = new ArrayList<>(options);
        matches.removeIf(option -> !option.startsWith(typed.toLowerCase(Locale.ROOT)));
        return matches;
    }

    private void openShopCommand(Player player, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("servidor") && usesOwnServerShop()) {
            serverMenus.openSection(player, args[1], 0);
            return;
        }
        boolean wantsServer = args.length == 1
                && (args[0].equalsIgnoreCase("servidor") || args[0].equalsIgnoreCase("bedrock"));
        if (wantsServer || !settings.marketEnabled()) {
            openServerShop(player);
            return;
        }
        if (args.length == 0) {
            menus.openHome(player);
            return;
        }
        PlayerShop shop = market.findByName(String.join(" ", args));
        if (shop == null) {
            player.sendMessage(settings.message("loja-nao-encontrada"));
        } else {
            menus.openShop(player, shop.owner, 0);
        }
    }

    /** Loja propria, a menos que comando-loja-servidor aponte para outro plugin. "shop" era o padrao antigo. */
    boolean usesOwnServerShop() {
        String command = settings.serverShopCommand();
        return command.isEmpty() || command.equalsIgnoreCase("shop");
    }

    /** Abre a loja propria ou executa, em nome do jogador, o comando definido no config.yml. */
    void openServerShop(Player player) {
        if (usesOwnServerShop()) {
            serverMenus.openSections(player, 0);
            return;
        }
        String target = settings.serverShopCommand();
        String name = target.split(" ")[0].toLowerCase(Locale.ROOT);
        if (name.startsWith("lojaplus:")) {
            name = name.substring("lojaplus:".length());
        }
        if (name.equals("p") || name.equals("ploja")) { // chamaria a si mesmo
            getLogger().warning("mercado.comando-loja-servidor precisa ser outro comando, nao /ploja.");
            player.sendMessage(settings.message("erro-interno"));
        } else if (!player.performCommand(target)) { // false = o comando nao existe neste servidor
            player.sendMessage(settings.message("loja-servidor-indisponivel"));
        }
    }

    /** /pvender abre a tela; tudo, mao [quantidade] ou <item> [quantidade] vendem direto. */
    private boolean sellCommand(Player player, String[] args) {
        if (args.length == 0) {
            serverMenus.openSell(player, 0);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("tudo")) {
            player.sendMessage(serverShop.sellAll(player));
            return true;
        }
        int amount = args.length == 1 ? 0 : Market.parseAmount(args[1]); // 0 = tudo deste item
        if (args.length > 2 || (args.length == 2 && amount < 1)) {
            return false;
        }
        ItemStack item;
        if (args[0].equalsIgnoreCase("mao")) {
            item = player.getInventory().getItemInMainHand();
        } else {
            Material material = Items.material(args[0]);
            item = material == null ? null : new ItemStack(material);
        }
        ServerShop.Product product = item == null || item.getType() == Material.AIR ? null : serverShop.sellable(item);
        player.sendMessage(product == null ? settings.message("nao-compramos") : serverShop.sell(player, product, amount));
        return true;
    }

    /** /peditar: muda a loja do servidor pelo jogo. preco e as remocoes tambem funcionam no console. */
    private boolean editCommand(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        ItemStack hand = sender instanceof Player ? ((Player) sender).getInventory().getItemInMainHand() : null;
        String result;
        if (action.equals("criarsecao") && args.length >= 2) {
            String title = args.length == 2 ? args[1] : String.join(" ", Arrays.copyOfRange(args, 2, args.length));
            result = serverShop.createSection(args[1].toLowerCase(Locale.ROOT), title, hand);
        } else if (action.equals("removersecao") && args.length == 2) {
            result = serverShop.deleteSection(args[1]);
        } else if (action.equals("additem") && args.length == 4) {
            result = serverShop.addProduct(args[1], hand, args[2], args[3]);
        } else if (action.equals("preco") && args.length == 5) {
            result = serverShop.changePrices(args[1], args[2], args[3], args[4]);
        } else if (action.equals("removeitem") && args.length == 3) {
            result = serverShop.removeProduct(args[1], args[2]);
        } else if (action.equals("reajustar") && args.length == 4) {
            result = serverShop.adjustPrices(args[1], args[2], args[3]);
        } else if ((action.equals("desativar") || action.equals("ativar")) && (args.length == 2 || args.length == 3)) {
            result = serverShop.setActive(args[1], args.length == 3 ? args[2] : null, hand, action.equals("ativar"));
        } else if (action.equals("desativados") && args.length == 1) {
            List<String> lines = serverShop.disabledLines();
            sender.sendMessage(settings.message(lines.isEmpty() ? "desativados-nenhum" : "desativados-titulo"));
            lines.forEach(sender::sendMessage);
            return true;
        } else {
            sender.sendMessage(settings.message("editar-comandos"));
            return true;
        }
        getLogger().info(sender.getName() + " usou /peditar " + String.join(" ", args));
        sender.sendMessage(result);
        return true;
    }

    /** /pimportar padrao ou economyshopgui mostra o que seria feito; com "confirmar", troca a loja. */
    private boolean importCommand(CommandSender sender, String[] args) {
        boolean confirmed = args.length == 2 && args[1].equalsIgnoreCase("confirmar");
        if (args.length > 0 && args[0].equalsIgnoreCase("padrao") && (args.length == 1 || confirmed)) {
            if (confirmed) {
                getLogger().info(sender.getName() + " carregou o catalogo padrao da loja");
            }
            sender.sendMessage(confirmed ? serverShop.resetToDefault() : settings.message("importar-padrao-previa"));
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("dinheiro") && (args.length == 1 || confirmed)) {
            importMoney(sender, confirmed);
            return true;
        }
        if (args.length == 0 || !args[0].equalsIgnoreCase("economyshopgui") || (args.length > 1 && !confirmed)) {
            return false;
        }
        ShopImporter importer = new ShopImporter(new File(getDataFolder().getParentFile(), "EconomyShopGUI"));
        if (!importer.read() || importer.items == 0) {
            sender.sendMessage(settings.message("importar-nada"));
            return true;
        }
        try {
            Files.createDirectories(getDataFolder().toPath());
            Files.write(new File(getDataFolder(), "importacao.txt").toPath(), importer.skipped, StandardCharsets.UTF_8);
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "Falha ao gravar importacao.txt", e);
        }
        if (confirmed) {
            getLogger().info(sender.getName() + " importou a loja do EconomyShopGUI");
            sender.sendMessage(serverShop.replaceWith(importer));
            sender.sendMessage(settings.message(usesOwnServerShop() ? "importar-apagar-pasta" : "importar-outra-loja"));
        } else {
            sender.sendMessage(settings.message("importar-previa", "%itens%", String.valueOf(importer.items),
                    "%secoes%", String.valueOf(importer.sections), "%moeda%", importer.currency));
        }
        if (!importer.skipped.isEmpty()) {
            sender.sendMessage(settings.message("importar-pulados", "%quantidade%", String.valueOf(importer.skipped.size())));
        }
        return true;
    }

    // ---------------------------------------------------------------- dinheiro

    private boolean showBalance(Player player, String[] args) {
        Currency economy = economy();
        if (args.length > 1) {
            return false;
        }
        if (economy == null) {
            player.sendMessage(settings.message("sem-moeda"));
            return true;
        }
        if (args.length == 0) {
            player.sendMessage(settings.message("saldo", "%valor%", economy.format(economy.balance(player))));
            return true;
        }
        OfflinePlayer target = findPlayer(args[0]);
        if (target == null || (!ownMoney && !target.isOnline())) { // nem todo plugin de dinheiro aceita offline
            player.sendMessage(settings.message("admin-jogador-desconhecido"));
        } else {
            player.sendMessage(settings.message("saldo-de", "%jogador%", args[0],
                    "%valor%", economy.format(economy.balance(target))));
        }
        return true;
    }

    private boolean payCommand(Player player, String[] args) {
        if (args.length != 2) {
            return false;
        }
        if (!ownMoney) {
            player.sendMessage(settings.message("dinheiro-de-outro-plugin"));
            return true;
        }
        OfflinePlayer target = findPlayer(args[0]);
        player.sendMessage(target == null ? settings.message("admin-jogador-desconhecido")
                : pay(player, target, args[0], Market.parsePrice(args[1], bank.isDecimal())));
        return true;
    }

    /** Transfere, avisa quem recebeu e devolve a mensagem para quem pagou. */
    String pay(Player player, OfflinePlayer target, String targetName, double amount) {
        if (amount <= 0.0) {
            return settings.message("valor-invalido");
        }
        if (target.getUniqueId().equals(player.getUniqueId())) {
            return settings.message("pagar-a-si");
        }
        if (bank.balance(player) < amount) {
            return settings.message("sem-saldo", "%total%", bank.format(amount));
        }
        try {
            bank.transfer(player, target, amount, settings.message("extrato-enviou", "%jogador%", targetName),
                    settings.message("extrato-recebeu", "%jogador%", player.getName()));
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "Falha no pagamento de " + player.getName(), e);
            return settings.message("erro-interno");
        }
        history.record(player.getName() + " pagou " + amount + " para " + targetName);
        Player online = Bukkit.getPlayer(target.getUniqueId());
        if (online != null) {
            online.sendMessage(settings.message("recebeu", "%jogador%", player.getName(), "%valor%", bank.format(amount)));
        }
        return settings.message("pagou", "%jogador%", targetName, "%valor%", bank.format(amount));
    }

    /** Guarda na poupanca ou retira dela, e devolve a mensagem para o jogador. */
    String moveSavings(Player player, double amount, boolean saving) {
        creditInterest(player); // o que ja rendeu nao se perde ao retirar tudo
        double available = saving ? bank.balance(player) : bank.saved(player);
        if (amount <= 0.0) {
            return settings.message("valor-invalido");
        }
        if (available < amount) {
            return settings.message("banco-so-tem", "%valor%", bank.format(available));
        }
        try {
            bank.moveSavings(player, amount, saving, LocalDate.now(settings.zone()),
                    settings.message(saving ? "extrato-guardou" : "extrato-retirou"));
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "Falha na poupanca de " + player.getName(), e);
            return settings.message("erro-interno");
        }
        history.record(player.getName() + (saving ? " guardou " : " retirou ") + amount + " na poupanca");
        return settings.message(saving ? "banco-guardou" : "banco-retirou", "%valor%", bank.format(amount));
    }

    /** Paga o rendimento dos dias que passaram. Chamado ao entrar no servidor e ao usar o banco. */
    void creditInterest(Player player) {
        try {
            double earned = bank.creditInterest(player, LocalDate.now(settings.zone()), settings.interestPercent(),
                    settings.interestMaximum(), settings.message("extrato-rendeu"));
            if (earned > 0.0) {
                history.record(player.getName() + " recebeu rendimento de " + earned);
                menus.tell(player, settings.message("banco-rendeu", "%valor%", bank.format(earned)));
            }
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "Falha no rendimento de " + player.getName(), e);
        }
    }

    /** /pbanco rendimento <porcentagem> [maximo por dia]. So para a equipe; funciona no console. */
    private void interestCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("lojaplus.admin")) {
            sender.sendMessage(settings.message("sem-permissao"));
            return;
        }
        double percent = args.length < 2 ? -1.0 : Market.parsePrice(args[1].replace("%", ""), true);
        double maximum = args.length < 3 ? settings.interestMaximum() : Market.parsePrice(args[2], true);
        if (!args[0].equalsIgnoreCase("rendimento") || args.length > 3 || percent < 0.0 || percent > 100.0 || maximum < 0.0) {
            sender.sendMessage(settings.message("banco-ajuda"));
            return;
        }
        if (saveSetting(sender, config -> {
            config.set("banco.rendimento-diario", percent);
            config.set("banco.rendimento-maximo", maximum);
        })) {
            getLogger().info(sender.getName() + " usou /pbanco " + String.join(" ", args));
            sender.sendMessage(settings.message("banco-rendimento-mudou", "%porcentagem%", String.valueOf(percent),
                    "%maximo%", bank.format(maximum)));
        }
    }

    private void showRichest(CommandSender sender) {
        if (!ownMoney) {
            sender.sendMessage(settings.message("dinheiro-de-outro-plugin"));
            return;
        }
        sender.sendMessage(settings.message("top-titulo"));
        int position = 1;
        for (Bank.Account account : bank.richest(10)) {
            sender.sendMessage(settings.message("top-linha", "%posicao%", String.valueOf(position++),
                    "%jogador%", account.name, "%valor%", bank.format(account.total() / 100.0)));
        }
    }

    /**
     * /pdinheiro: dar, tirar e definir mudam o saldo de um jogador (e assim que a equipe cria dinheiro);
     * nome, inicial e formato mudam a configuracao. Funciona no console.
     */
    private boolean moneyAdminCommand(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (action.equals("modo") && args.length == 2) {
            changeMoneyMode(sender, args[1].toLowerCase(Locale.ROOT));
        } else if (action.equals("ver") && args.length == 1) {
            if (ownMoney) {
                showMoneySettings(sender);
            }
            showIntegration(sender);
        } else if (!ownMoney) {
            sender.sendMessage(settings.message("dinheiro-de-outro-plugin"));
            sender.sendMessage(settings.message("dinheiro-ajuda-modo"));
        } else if (action.equals("nome") && args.length == 3) {
            renameCurrency(sender, args[1].replace('_', ' '), args[2].replace('_', ' '));
        } else if (action.equals("inicial") && args.length == 2) {
            changeStartingBalance(sender, args[1]);
        } else if (action.equals("formato") && args.length >= 2) {
            changeCurrencyFormat(sender, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
        } else if ((action.equals("dar") || action.equals("tirar") || action.equals("definir")) && args.length == 3) {
            changeBalance(sender, action, args);
        } else {
            sender.sendMessage(settings.message("dinheiro-ajuda"));
            sender.sendMessage(settings.message("dinheiro-ajuda-modo"));
        }
        return true;
    }

    private void changeMoneyMode(CommandSender sender, String mode) {
        if (!MONEY_MODES.contains(mode)) {
            sender.sendMessage(settings.message("dinheiro-ajuda-modo"));
        } else if (saveSetting(sender, config -> config.set("dinheiro.modo", mode))) {
            getLogger().info(sender.getName() + " mudou dinheiro.modo para " + mode);
            sender.sendMessage(settings.message("dinheiro-modo-mudou", "%modo%", mode));
        }
    }

    private void showIntegration(CommandSender sender) {
        boolean vault = getServer().getPluginManager().isPluginEnabled("Vault");
        VaultCurrency other = vault ? VaultCurrency.other(this) : null;
        String none = settings.message("integracao-nenhum");
        sender.sendMessage(settings.message("integracao", "%modo%", settings.moneyMode(),
                "%uso%", ownMoney ? "LojaPlus" : other == null ? none : other.pluginName(),
                "%outro%", other == null ? none : other.pluginName(),
                "%vault%", settings.message(vault ? "integracao-ligado" : "integracao-falta"),
                "%papi%", settings.message(getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")
                        ? "integracao-ligado" : "integracao-falta")));
    }

    /** /pimportar dinheiro: traz os saldos do outro plugin de dinheiro. Sem "confirmar", so mostra a previa. */
    private void importMoney(CommandSender sender, boolean confirmed) {
        if (!ownMoney) {
            sender.sendMessage(settings.message("importar-dinheiro-modo"));
            return;
        }
        VaultCurrency other = getServer().getPluginManager().isPluginEnabled("Vault") ? VaultCurrency.other(this) : null;
        if (other == null) {
            sender.sendMessage(settings.message("importar-dinheiro-nenhum"));
            return;
        }
        Map<OfflinePlayer, Double> balances = other.allBalances(getLogger());
        balances.replaceAll((player, balance) -> bank.acceptable(balance));
        if (balances.isEmpty()) {
            sender.sendMessage(settings.message("importar-dinheiro-vazio", "%plugin%", other.pluginName()));
            return;
        }
        String count = String.valueOf(balances.size());
        if (!confirmed) {
            double total = balances.values().stream().mapToDouble(Double::doubleValue).sum();
            sender.sendMessage(settings.message("importar-dinheiro-previa", "%contas%", count,
                    "%plugin%", other.pluginName(), "%total%", bank.format(total)));
            return;
        }
        String backup = backupBalances(sender);
        if (backup == null) {
            return;
        }
        int failed = bank.replaceBalances(balances, settings.message("extrato-importado", "%plugin%", other.pluginName()));
        String log = sender.getName() + " trouxe " + count + " saldos de " + other.pluginName();
        getLogger().info(log);
        history.record(log);
        sender.sendMessage(settings.message("importar-dinheiro-feito", "%contas%", String.valueOf(balances.size() - failed),
                "%plugin%", other.pluginName(), "%backup%", backup));
        if (failed > 0) {
            sender.sendMessage(settings.message("economia-falhas", "%quantidade%", String.valueOf(failed)));
        }
    }

    /** Nome da copia, ou null se nao deu para copiar; nesse caso o aviso ja foi enviado. */
    private String backupBalances(CommandSender sender) {
        try {
            return bank.backup("saldos-" + LocalDateTime.now(settings.zone())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")));
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Falha ao copiar os saldos; nada foi mudado.", e);
            sender.sendMessage(settings.message("erro-interno"));
            return null;
        }
    }

    /** /peconomia: muda o dinheiro de todos os jogadores de uma vez. Sem "confirmar", so mostra a previa. */
    private void economyCommand(CommandSender sender, String[] args) {
        if (!ownMoney) {
            sender.sendMessage(settings.message("dinheiro-de-outro-plugin"));
            return;
        }
        if (args.length == 0) {
            int accounts = bank.accountCount();
            sender.sendMessage(settings.message("economia-resumo", "%contas%", String.valueOf(accounts),
                    "%total%", bank.format(bank.totalMoney()),
                    "%media%", bank.format(accounts == 0 ? 0.0 : Market.cents(bank.totalMoney() / accounts))));
            sender.sendMessage(settings.message("economia-ajuda"));
            return;
        }
        boolean confirmed = args.length == 3 && args[2].equalsIgnoreCase("confirmar");
        LongUnaryOperator change = args.length == 2 || confirmed ? economyChange(args[0].toLowerCase(Locale.ROOT), args[1]) : null;
        if (change == null) {
            sender.sendMessage(settings.message("economia-ajuda"));
            return;
        }
        boolean withSavings = !args[0].equalsIgnoreCase("dar"); // porcentagem vale para a poupanca tambem
        String before = bank.format(bank.totalMoney());
        if (!confirmed) {
            sender.sendMessage(settings.message("economia-previa", "%contas%", String.valueOf(bank.accountCount()),
                    "%antes%", before, "%depois%", bank.format(bank.totalAfter(change, withSavings)),
                    "%comando%", "/peconomia " + args[0] + " " + args[1] + " confirmar"));
            return;
        }
        String backup = backupBalances(sender);
        if (backup == null) {
            return;
        }
        int failed = bank.changeAll(change, withSavings, settings.message("extrato-economia"));
        String log = sender.getName() + " usou /peconomia " + String.join(" ", args);
        getLogger().info(log);
        history.record(log);
        sender.sendMessage(settings.message("economia-feito", "%antes%", before,
                "%depois%", bank.format(bank.totalMoney()), "%backup%", backup));
        if (failed > 0) {
            sender.sendMessage(settings.message("economia-falhas", "%quantidade%", String.valueOf(failed)));
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.sendMessage(settings.message("economia-aviso", "%valor%", bank.format(bank.balance(online))));
        }
    }

    /** null se os argumentos forem invalidos. As contas sao em centavos. */
    private LongUnaryOperator economyChange(String action, String text) {
        if (action.equals("dar")) {
            double amount = Market.parsePrice(text, bank.isDecimal());
            long cents = Math.round(amount * 100.0);
            return amount > 0.0 ? balance -> balance + cents : null;
        }
        double percent = Market.parsePrice(text.replace("%", ""), true);
        if (action.equals("aumentar") && percent > 0.0 && percent <= 1000.0) {
            return balance -> Math.round(balance * (1.0 + percent / 100.0));
        }
        if (action.equals("diminuir") && percent > 0.0 && percent < 100.0) {
            return balance -> Math.round(balance * (1.0 - percent / 100.0));
        }
        return null;
    }

    private void renameCurrency(CommandSender sender, String singular, String plural) {
        // % e & quebrariam as mensagens que usam o nome
        if (!singular.matches("[^%&\u00a7]{1,24}") || !plural.matches("[^%&\u00a7]{1,24}")) {
            sender.sendMessage(settings.message("dinheiro-nome-invalido"));
            return;
        }
        saveMoneySetting(sender, config -> {
            config.set("dinheiro.nome-singular", singular);
            config.set("dinheiro.nome-plural", plural);
        });
    }

    private void changeStartingBalance(CommandSender sender, String text) {
        double amount = Market.parsePrice(text, bank.isDecimal());
        if (amount < 0.0) {
            sender.sendMessage(settings.message("valor-invalido"));
            return;
        }
        saveMoneySetting(sender, config -> config.set("dinheiro.saldo-inicial", amount));
    }

    private void changeCurrencyFormat(CommandSender sender, String format) {
        String rest = format.replace("%valor%", "").replace("%nome%", "");
        if (!format.contains("%valor%") || !rest.matches("[^%&\u00a7]{0,24}")) {
            sender.sendMessage(settings.message("dinheiro-formato-invalido"));
            return;
        }
        saveMoneySetting(sender, config -> config.set("dinheiro.formato", format));
    }

    private void saveMoneySetting(CommandSender sender, Consumer<YamlConfiguration> change) {
        if (saveSetting(sender, change)) {
            showMoneySettings(sender);
        }
    }

    /**
     * Muda o config.yml em disco e recarrega. Le o arquivo de novo antes, para nao apagar o que
     * alguem editou a mao; se ele tiver erro, nao mexe. Em caso de falha avisa e retorna false.
     */
    private boolean saveSetting(CommandSender sender, Consumer<YamlConfiguration> change) {
        File file = new File(getDataFolder(), "config.yml");
        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(file);
            change.accept(yaml);
            Items.saveSafely(yaml, file);
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().log(Level.SEVERE, "Falha ao mudar o config.yml", e);
            sender.sendMessage(settings.message("erro-interno"));
            return false;
        }
        reloadConfig();
        settings = new Settings(getConfig(), getLogger());
        return true;
    }

    /** /plimitevenda ativar, desativar ou definir <valor> [grupo]. So para a equipe; funciona no console. */
    private void limitAdminCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("lojaplus.admin")) {
            sender.sendMessage(settings.message("sem-permissao"));
            return;
        }
        Currency economy = economy();
        if (economy == null) {
            sender.sendMessage(settings.message("sem-moeda"));
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        String group = args.length == 3 ? args[2].toLowerCase(Locale.ROOT) : Settings.DEFAULT_GROUP;
        Consumer<YamlConfiguration> change;
        if (args.length == 1 && (action.equals("ativar") || action.equals("desativar"))) {
            change = config -> config.set("limite-diario.ativo", action.equals("ativar"));
        } else if (action.equals("definir") && (args.length == 2 || args.length == 3) && group.matches("[a-z0-9_-]{1,32}")) {
            double amount = Market.parsePrice(args[1], economy.isDecimal());
            if (amount <= 0.0) {
                sender.sendMessage(settings.message("valor-invalido"));
                return;
            }
            change = config -> config.set("limite-diario.grupos." + group + "." + economy.key(), amount);
        } else {
            sender.sendMessage(settings.message("limite-ajuda"));
            return;
        }
        if (!saveSetting(sender, change)) {
            return;
        }
        getLogger().info(sender.getName() + " usou /plimitevenda " + String.join(" ", args));
        Double limit = settings.groupLimit(group, economy.key());
        sender.sendMessage(settings.message(settings.limitEnabled() ? "limite-ligado" : "limite-desligado",
                "%grupo%", group, "%limite%", limit == null ? settings.message("limite-nenhum") : economy.format(limit)));
        if (!group.equals(Settings.DEFAULT_GROUP)) {
            sender.sendMessage(settings.message("limite-permissao", "%grupo%", group));
        }
    }

    private void showMoneySettings(CommandSender sender) {
        sender.sendMessage(settings.message("dinheiro-config",
                "%singular%", settings.currencySingular(), "%plural%", settings.currencyPlural(),
                "%inicial%", bank.format(settings.startingBalance()), "%exemplo%", bank.format(1234.5)));
    }

    private void changeBalance(CommandSender sender, String action, String[] args) {
        double amount = Market.parsePrice(args[2], bank.isDecimal());
        OfflinePlayer target = findPlayer(args[1]);
        if (amount < 0.0 || (amount == 0.0 && !action.equals("definir"))) {
            sender.sendMessage(settings.message("valor-invalido"));
            return;
        }
        if (target == null) {
            sender.sendMessage(settings.message("admin-jogador-desconhecido"));
            return;
        }
        if (action.equals("tirar") && bank.balance(target) < amount) {
            sender.sendMessage(settings.message("dinheiro-saldo-menor", "%jogador%", args[1],
                    "%valor%", bank.format(bank.balance(target))));
            return;
        }
        try {
            if (action.equals("dar")) {
                bank.deposit(target, amount, settings.message("extrato-equipe"));
            } else if (action.equals("tirar")) {
                bank.withdraw(target, amount, settings.message("extrato-equipe"));
            } else {
                bank.set(target, amount, settings.message("extrato-equipe"));
            }
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "Falha em /pdinheiro", e);
            sender.sendMessage(settings.message("erro-interno"));
            return;
        }
        String log = sender.getName() + " usou /pdinheiro " + String.join(" ", args);
        getLogger().info(log);
        history.record(log);
        sender.sendMessage(settings.message("saldo-de", "%jogador%", args[1], "%valor%", bank.format(bank.balance(target))));
        Player online = Bukkit.getPlayer(target.getUniqueId());
        if (online != null && action.equals("dar")) {
            online.sendMessage(settings.message("recebeu-da-equipe", "%valor%", bank.format(amount)));
        }
    }

    private void showInventoryValue(Player player) {
        Currency economy = economy();
        List<ServerShop.SaleLine> lines = serverShop.saleLines(player);
        if (economy == null || lines.isEmpty()) {
            player.sendMessage(settings.message(economy == null ? "sem-moeda" : "valor-vazio"));
            return;
        }
        player.sendMessage(settings.message("valor-titulo"));
        for (ServerShop.SaleLine line : lines) {
            player.sendMessage(settings.message("valor-item", "%quantidade%", String.valueOf(line.amount),
                    "%item%", Items.nameOf(line.product.item)));
        }
        player.sendMessage(settings.message("valor-total", "%total%", economy.format(ServerShop.total(lines, economy))));
    }

    private void showLimits(Player player) {
        if (!settings().limitEnabled() || player.hasPermission(Settings.BYPASS)) {
            player.sendMessage(settings().message("limite-sem"));
            return;
        }
        Set<String> currencies = settings().currencies();
        boolean any = false;
        for (String currency : currencies) {
            Double limit = settings().limitFor(player, currency);
            if (limit == null) {
                continue;
            }
            any = true;
            player.sendMessage(settings().message("limite-status",
                    "%usado%", format(currency, dailyLimit().used(player.getUniqueId(), currency)),
                    "%limite%", format(currency, limit)));
        }
        if (!any) {
            player.sendMessage(settings().message("limite-sem"));
        }
    }

    private String format(String currency, double value) {
        Currency economy = economy();
        if (economy != null && economy.key().equalsIgnoreCase(currency)) {
            return economy.format(value);
        }
        return String.format("%.2f", value);
    }

    /** null = pode vender; senao, a mensagem explicando que o limite diario seria ultrapassado. */
    String refuseByDailyLimit(Player player, Currency economy, double value) {
        if (!settings.limitEnabled() || player.hasPermission(Settings.BYPASS)) {
            return null;
        }
        Double limit = settings.limitFor(player, economy.key());
        if (limit == null || dailyLimit.fits(player.getUniqueId(), economy.key(), value, limit)) {
            return null;
        }
        double left = Math.max(0.0, limit - dailyLimit.used(player.getUniqueId(), economy.key()));
        return settings.message("limite-atingido", "%venda%", economy.format(value), "%restante%", economy.format(left));
    }

    /** Soma a venda ao limite do dia e avisa a equipe se o valor for alto. */
    void recordSale(Player seller, String currency, int amount, double value, String formatted) {
        dailyLimit.add(seller.getUniqueId(), currency, value);
        Double alert = settings.alertFor(currency);
        if (alert == null || value < alert) {
            return;
        }
        String text = settings.message("alerta-venda", "%jogador%", seller.getName(),
                "%quantidade%", String.valueOf(amount), "%valor%", formatted);
        Bukkit.getConsoleSender().sendMessage(text);
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("lojaplus.alertas")) {
                online.sendMessage(text);
            }
        }
    }

    /** /padmin <acao> <jogador> [id]. Tambem funciona no console. */
    private boolean adminCommand(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!ADMIN_ACTIONS.contains(action) || args.length != (action.equals("removeitem") ? 3 : 2)) {
            return false;
        }
        String result;
        if (action.equals("bloquear") || action.equals("desbloquear")) {
            OfflinePlayer target = findPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(settings.message("admin-jogador-desconhecido"));
                return true;
            }
            result = market.adminSetBlocked(target.getUniqueId(), args[1], action.equals("bloquear"));
        } else {
            PlayerShop shop = market.findByName(args[1]);
            if (shop == null) {
                sender.sendMessage(settings.message("loja-nao-encontrada"));
                return true;
            }
            if (action.equals("ver")) {
                showShopToStaff(sender, shop);
                return true;
            }
            result = action.equals("removeitem") ? market.adminRemoveOffer(shop, args[2]) : market.adminRemoveShop(shop);
        }
        getLogger().info(sender.getName() + " usou /padmin " + String.join(" ", args));
        sender.sendMessage(result);
        return true;
    }

    /** Procura so em quem ja entrou no servidor, sem consultar a internet (funciona com nomes do Bedrock). */
    private OfflinePlayer findPlayer(String name) {
        OfflinePlayer found = findExactPlayer(name);
        return found == null ? findExactPlayer(Market.BEDROCK_PREFIX + name) : found;
    }

    private OfflinePlayer findExactPlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        UUID owner = bank.findByName(name);
        if (owner != null) {
            return Bukkit.getOfflinePlayer(owner);
        }
        PlayerShop record = market.findRecord(name);
        if (record != null) {
            return Bukkit.getOfflinePlayer(record.owner);
        }
        for (OfflinePlayer known : Bukkit.getOfflinePlayers()) {
            if (name.equalsIgnoreCase(known.getName())) {
                return known;
            }
        }
        return null;
    }

    private void showShopToStaff(CommandSender sender, PlayerShop shop) {
        Currency economy = market.economy();
        sender.sendMessage(settings.message(shop.blocked ? "admin-ver-bloqueada" : "admin-ver-titulo",
                "%jogador%", shop.ownerName, "%quantidade%", String.valueOf(shop.offers.size())));
        for (PlayerShop.Offer offer : shop.offers.values()) {
            sender.sendMessage(settings.message("lista-item", "%id%", String.valueOf(offer.id),
                    "%item%", Items.nameOf(offer.item), "%estoque%", String.valueOf(offer.stock),
                    "%preco%", economy == null ? String.valueOf(offer.price) : economy.format(offer.price)));
        }
    }

    /** false = argumentos errados; o Bukkit mostra o "usage" do plugin.yml. */
    private boolean ownerCommand(Player player, String command, String[] args) {
        switch (command) {
            case "minhaloja":
                ownerMenus.openShop(player, 0);
                return true;
            case "criarloja":
                player.sendMessage(market.create(player));
                return true;
            case "additem":
                if (args.length != 2) {
                    return false;
                }
                player.sendMessage(market.addOffer(player, args[0], args[1]));
                return true;
            case "listaritem":
                listOffers(player);
                return true;
            case "reporitem":
                if (args.length != 1 && args.length != 2) {
                    return false;
                }
                player.sendMessage(market.restock(player, args[0], args.length == 2 ? args[1] : null));
                return true;
            case "removeitem":
                if (args.length != 1) {
                    listOffers(player); // sem o id, mostra a lista para o jogador escolher
                    return false;
                }
                player.sendMessage(market.removeOffer(player, args[0]));
                return true;
            case "removerloja":
                boolean confirmed = args.length == 1 && args[0].equalsIgnoreCase("confirmar");
                player.sendMessage(confirmed ? market.removeShop(player) : settings.message("confirmar-remocao"));
                return true;
            default:
                return false;
        }
    }

    private void listOffers(Player player) {
        PlayerShop shop = market.shopOf(player.getUniqueId());
        Currency economy = market.economy();
        if (shop == null || shop.offers.isEmpty() || economy == null) {
            player.sendMessage(settings.message(shop == null ? "sem-loja" : economy == null ? "sem-moeda" : "loja-vazia"));
            return;
        }
        player.sendMessage(settings.message("lista-titulo"));
        for (PlayerShop.Offer offer : shop.offers.values()) {
            player.sendMessage(settings.message("lista-item", "%id%", String.valueOf(offer.id),
                    "%item%", Items.nameOf(offer.item), "%estoque%", String.valueOf(offer.stock),
                    "%preco%", economy.format(offer.price)));
        }
    }

    private File dataFile() {
        return new File(getDataFolder(), "dados.properties");
    }

    private void saveData() {
        try {
            dailyLimit.save(dataFile());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Falha ao salvar dados.properties", e);
        }
    }
}
