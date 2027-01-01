package br.lojaplus;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;

/** Oferece o dinheiro do LojaPlus aos outros plugins. So e carregada quando o Vault esta ligado. */
final class VaultProvider implements Economy {
    private static final EconomyResponse NO_BANKS =
            new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "LojaPlus nao tem bancos");

    private final LojaPlus plugin;
    private final Bank bank;

    private VaultProvider(LojaPlus plugin, Bank bank) {
        this.plugin = plugin;
        this.bank = bank;
    }

    static void register(LojaPlus plugin, Bank bank) {
        Bukkit.getServicesManager().register(Economy.class, new VaultProvider(plugin, bank), plugin, ServicePriority.Highest);
    }

    /**
     * Com o modo "proprio", o dinheiro do LojaPlus vale para todos. Se outro plugin se registrou
     * com a mesma prioridade, ele passou na frente: voltamos para o primeiro lugar.
     */
    static void keepFirst(LojaPlus plugin, Bank bank) {
        Economy current = Bukkit.getServicesManager().load(Economy.class);
        if (current instanceof VaultProvider) {
            return;
        }
        Bukkit.getServicesManager().unregisterAll(plugin);
        register(plugin, bank);
        plugin.getLogger().warning("O dinheiro de " + (current == null ? "?" : current.getName())
                + " tinha passado na frente do LojaPlus no Vault. Corrigido, mas desligue o dinheiro dele se puder.");
    }

    /** null se o jogador nunca teve conta. Nao consulta a internet. */
    private OfflinePlayer find(String name) {
        OfflinePlayer online = name == null ? null : Bukkit.getPlayerExact(name);
        UUID id = online != null || name == null ? null : bank.findByName(name);
        return id == null ? online : Bukkit.getOfflinePlayer(id);
    }

    private boolean exists(OfflinePlayer player) {
        return player != null && bank.hasAccount(player.getUniqueId());
    }

    private boolean create(OfflinePlayer player) {
        if (player == null || exists(player)) {
            return false;
        }
        bank.onJoin(player);
        return exists(player);
    }

    /** Jogador so ganha conta ao entrar no servidor; cidades e faccoes de outros plugins, quando pedirem. */
    private boolean create(String name) {
        OfflinePlayer player = find(name);
        if (player != null || name == null || Bank.isPlayerName(name)) {
            return create(player);
        }
        try {
            bank.createForPlugin(name);
            return true;
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao abrir a conta " + name, e);
            return false;
        }
    }

    private double balance(OfflinePlayer player) {
        return player == null ? 0.0 : bank.balance(player);
    }

    private EconomyResponse move(OfflinePlayer player, double amount, boolean withdraw) {
        if (player == null) {
            return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "Jogador desconhecido");
        }
        try {
            if (withdraw) {
                bank.withdraw(player, amount, plugin.settings().message("extrato-outro-plugin"));
            } else {
                bank.deposit(player, amount, plugin.settings().message("extrato-outro-plugin"));
            }
            return new EconomyResponse(amount, bank.balance(player), EconomyResponse.ResponseType.SUCCESS, null);
        } catch (RuntimeException e) {
            return new EconomyResponse(0, bank.balance(player), EconomyResponse.ResponseType.FAILURE, e.getMessage());
        }
    }

    @Override
    public boolean isEnabled() {
        return plugin.moneyReady();
    }

    @Override
    public String getName() {
        return "LojaPlus";
    }

    @Override
    public boolean hasBankSupport() {
        return false;
    }

    @Override
    public int fractionalDigits() {
        return bank.isDecimal() ? 2 : 0;
    }

    @Override
    public String format(double amount) {
        return bank.format(amount);
    }

    @Override
    public String currencyNamePlural() {
        return plugin.settings().currencyPlural();
    }

    @Override
    public String currencyNameSingular() {
        return plugin.settings().currencySingular();
    }

    @Override
    @Deprecated
    public boolean hasAccount(String playerName) {
        return exists(find(playerName));
    }

    @Override
    public boolean hasAccount(OfflinePlayer player) {
        return exists(player);
    }

    @Override
    @Deprecated
    public boolean hasAccount(String playerName, String worldName) {
        return exists(find(playerName));
    }

    @Override
    public boolean hasAccount(OfflinePlayer player, String worldName) {
        return exists(player);
    }

    @Override
    @Deprecated
    public double getBalance(String playerName) {
        return balance(find(playerName));
    }

    @Override
    public double getBalance(OfflinePlayer player) {
        return balance(player);
    }

    @Override
    @Deprecated
    public double getBalance(String playerName, String world) {
        return balance(find(playerName));
    }

    @Override
    public double getBalance(OfflinePlayer player, String world) {
        return balance(player);
    }

    @Override
    @Deprecated
    public boolean has(String playerName, double amount) {
        return balance(find(playerName)) >= amount;
    }

    @Override
    public boolean has(OfflinePlayer player, double amount) {
        return balance(player) >= amount;
    }

    @Override
    @Deprecated
    public boolean has(String playerName, String worldName, double amount) {
        return balance(find(playerName)) >= amount;
    }

    @Override
    public boolean has(OfflinePlayer player, String worldName, double amount) {
        return balance(player) >= amount;
    }

    @Override
    @Deprecated
    public EconomyResponse withdrawPlayer(String playerName, double amount) {
        return move(find(playerName), amount, true);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
        return move(player, amount, true);
    }

    @Override
    @Deprecated
    public EconomyResponse withdrawPlayer(String playerName, String worldName, double amount) {
        return move(find(playerName), amount, true);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, String worldName, double amount) {
        return move(player, amount, true);
    }

    @Override
    @Deprecated
    public EconomyResponse depositPlayer(String playerName, double amount) {
        return move(find(playerName), amount, false);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
        return move(player, amount, false);
    }

    @Override
    @Deprecated
    public EconomyResponse depositPlayer(String playerName, String worldName, double amount) {
        return move(find(playerName), amount, false);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, String worldName, double amount) {
        return move(player, amount, false);
    }

    @Override
    public EconomyResponse createBank(String name, String player) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse createBank(String name, OfflinePlayer player) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse deleteBank(String name) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse bankBalance(String name) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse bankHas(String name, double amount) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse bankWithdraw(String name, double amount) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse bankDeposit(String name, double amount) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse isBankOwner(String name, String playerName) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse isBankOwner(String name, OfflinePlayer player) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse isBankMember(String name, String playerName) {
        return NO_BANKS;
    }

    @Override
    public EconomyResponse isBankMember(String name, OfflinePlayer player) {
        return NO_BANKS;
    }

    @Override
    public List<String> getBanks() {
        return Collections.emptyList();
    }

    @Override
    @Deprecated
    public boolean createPlayerAccount(String playerName) {
        return create(playerName);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player) {
        return create(player);
    }

    @Override
    @Deprecated
    public boolean createPlayerAccount(String playerName, String worldName) {
        return create(playerName);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player, String worldName) {
        return create(player);
    }
}
