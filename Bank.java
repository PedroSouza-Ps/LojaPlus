package br.lojaplus;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongUnaryOperator;
import java.util.logging.Level;
import org.bukkit.OfflinePlayer;

/**
 * Dinheiro proprio do LojaPlus. Um arquivo pequeno por jogador em plugins/LojaPlus/saldos,
 * gravado a cada mudanca: uma queda do servidor nao desfaz compras nem duplica dinheiro.
 * Os valores sao guardados em centavos inteiros, para nao acumular erro de arredondamento.
 * Os metodos sao synchronized porque outros plugins podem chamar pelo Vault fora da thread principal.
 */
final class Bank implements Currency {
    /** 10 trilhoes; longe do limite do long e do que um double representa com exatidao. */
    private static final long MAX_CENTS = 1_000_000_000_000_000L;

    static final class Account {
        final UUID owner;
        final String name;
        final long cents;

        Account(UUID owner, String name, long cents) {
            this.owner = owner;
            this.name = name;
            this.cents = cents;
        }
    }

    private final LojaPlus plugin;
    private final File folder;
    private final Map<UUID, Account> accounts = new HashMap<>();
    /** Contas cujo arquivo nao pode ser lido: nunca gravamos por cima. */
    private final Set<UUID> unreadable = new HashSet<>();

    Bank(LojaPlus plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "saldos");
    }

    // ---------------------------------------------------------------- arquivos

    synchronized void load() {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".properties"));
        for (File file : files == null ? new File[0] : files) {
            UUID owner;
            try {
                owner = UUID.fromString(file.getName().replace(".properties", ""));
            } catch (IllegalArgumentException e) {
                continue; // nao e uma conta
            }
            Properties data = new Properties();
            try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                data.load(reader);
                accounts.put(owner, new Account(owner, data.getProperty("nome", "?"),
                        Long.parseLong(data.getProperty("centavos", ""))));
            } catch (IOException | RuntimeException e) {
                unreadable.add(owner);
                plugin.getLogger().log(Level.SEVERE, "Saldo ilegivel, conta bloqueada (arquivo nao alterado): " + file, e);
            }
        }
    }

    /** Grava e so entao passa a valer. Lanca IllegalStateException se nao der, e nada muda. */
    private void store(Account account) {
        if (unreadable.contains(account.owner)) {
            throw new IllegalStateException("Conta com arquivo ilegivel: " + account.owner);
        }
        Properties data = new Properties();
        data.setProperty("nome", account.name);
        data.setProperty("centavos", String.valueOf(account.cents));
        File file = new File(folder, account.owner + ".properties");
        File temp = new File(folder, account.owner + ".properties.tmp");
        try {
            Files.createDirectories(folder.toPath());
            try (Writer writer = Files.newBufferedWriter(temp.toPath(), StandardCharsets.UTF_8)) {
                data.store(writer, null);
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("Nao foi possivel gravar o saldo de " + account.name, e);
        }
        accounts.put(account.owner, account);
    }

    // ---------------------------------------------------------------- contas

    /** Conta atual ou uma nova com o saldo inicial, que so e gravada na primeira mudanca ou entrada. */
    private Account account(OfflinePlayer player) {
        Account found = accounts.get(player.getUniqueId());
        if (found != null) {
            return found;
        }
        String name = player.getName() == null ? "?" : player.getName();
        long start = unreadable.contains(player.getUniqueId()) ? 0L : toCents(plugin.settings().startingBalance());
        return new Account(player.getUniqueId(), name, start);
    }

    /** Cria a conta na primeira entrada e mantem o nome atualizado. */
    synchronized void onJoin(OfflinePlayer player) {
        Account account = account(player);
        if (accounts.containsKey(account.owner) && account.name.equals(player.getName())) {
            return;
        }
        try {
            store(new Account(account.owner, player.getName(), account.cents));
        } catch (IllegalStateException e) {
            plugin.getLogger().log(Level.SEVERE, "Falha ao abrir a conta de " + player.getName(), e);
        }
    }

    synchronized boolean hasAccount(UUID owner) {
        return accounts.containsKey(owner);
    }

    synchronized UUID findByName(String name) {
        for (Account account : accounts.values()) {
            if (account.name.equalsIgnoreCase(name)) {
                return account.owner;
            }
        }
        return null;
    }

    synchronized List<Account> richest(int count) {
        List<Account> sorted = new ArrayList<>(accounts.values());
        sorted.sort((a, b) -> Long.compare(b.cents, a.cents));
        return sorted.subList(0, Math.min(count, sorted.size()));
    }

    // ---------------------------------------------------------------- movimentos

    private static long toCents(double amount) {
        return Math.round(amount * 100.0);
    }

    private static long checkedCents(double amount) {
        long cents = toCents(amount);
        if (Double.isNaN(amount) || cents < 0 || cents > MAX_CENTS) {
            throw new IllegalArgumentException("Valor invalido: " + amount);
        }
        return cents;
    }

    private void change(OfflinePlayer player, long newCents) {
        if (newCents < 0 || newCents > MAX_CENTS) {
            throw new IllegalStateException("Saldo fora do limite: " + newCents);
        }
        Account account = account(player);
        store(new Account(account.owner, account.name, newCents));
    }

    @Override
    public synchronized double balance(OfflinePlayer player) {
        return account(player).cents / 100.0;
    }

    @Override
    public synchronized void withdraw(OfflinePlayer player, double amount) {
        change(player, account(player).cents - checkedCents(amount));
    }

    @Override
    public synchronized void deposit(OfflinePlayer player, double amount) {
        change(player, account(player).cents + checkedCents(amount));
    }

    synchronized void set(OfflinePlayer player, double amount) {
        change(player, checkedCents(amount));
    }

    /** Se o deposito falhar, devolve a quem pagou. */
    synchronized void transfer(OfflinePlayer from, OfflinePlayer to, double amount) {
        withdraw(from, amount);
        try {
            deposit(to, amount);
        } catch (RuntimeException e) {
            deposit(from, amount);
            throw e;
        }
    }

    // ---------------------------------------------------------------- todas as contas

    synchronized int accountCount() {
        return accounts.size();
    }

    synchronized double totalMoney() {
        long cents = 0;
        for (Account account : accounts.values()) {
            cents += account.cents;
        }
        return cents / 100.0;
    }

    /** Saldos entre 0 e o maximo. A mesma conta e usada na previa e na mudanca de verdade. */
    private static long clamped(LongUnaryOperator change, long cents) {
        return Math.max(0L, Math.min(MAX_CENTS, change.applyAsLong(cents)));
    }

    synchronized double totalAfter(LongUnaryOperator change) {
        long cents = 0;
        for (Account account : accounts.values()) {
            cents += clamped(change, account.cents);
        }
        return cents / 100.0;
    }

    /** Copia a pasta de saldos para backups/. Lanca IOException se nao conseguir copiar tudo. */
    synchronized String backup(String name) throws IOException {
        File target = new File(plugin.getDataFolder(), "backups/" + name);
        Files.createDirectories(target.toPath());
        File[] files = folder.listFiles((dir, file) -> file.endsWith(".properties"));
        for (File file : files == null ? new File[0] : files) {
            Files.copy(file.toPath(), new File(target, file.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        return name;
    }

    /** Muda todas as contas. Retorna em quantas nao foi possivel gravar; essas ficam como estavam. */
    synchronized int changeAll(LongUnaryOperator change) {
        int failed = 0;
        for (Account account : new ArrayList<>(accounts.values())) {
            try {
                store(new Account(account.owner, account.name, clamped(change, account.cents)));
            } catch (IllegalStateException e) {
                failed++;
                plugin.getLogger().log(Level.SEVERE, "Saldo nao alterado: " + account.name, e);
            }
        }
        return failed;
    }

    // ---------------------------------------------------------------- exibicao

    @Override
    public String key() {
        return "VAULT"; // mesmo nome em limite-diario e alerta-venda, seja qual for o plugin de dinheiro
    }

    /** 1234.5 vira "1.234,50 moedas"; valores inteiros ficam sem os centavos. */
    @Override
    public String format(double amount) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.ROOT);
        symbols.setGroupingSeparator('.');
        symbols.setDecimalSeparator(',');
        boolean whole = toCents(amount) % 100 == 0;
        String number = new DecimalFormat(whole ? "#,##0" : "#,##0.00", symbols).format(amount);
        String name = toCents(amount) == 100 ? plugin.settings().currencySingular() : plugin.settings().currencyPlural();
        return plugin.settings().currencyFormat().replace("%valor%", number).replace("%nome%", name);
    }

    @Override
    public boolean isDecimal() {
        return plugin.settings().currencyHasCents();
    }
}
