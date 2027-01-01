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
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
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

    /** Movimentos guardados por conta: uma pagina do menu. */
    private static final int STATEMENT_SIZE = 28;
    /** Quem some por muito tempo recebe no maximo estes dias de rendimento. */
    private static final int MAX_INTEREST_DAYS = 7;

    /** Uma linha do extrato. */
    static final class Entry {
        final long time;
        final long cents;
        final String text;

        Entry(long time, long cents, String text) {
            this.time = time;
            this.cents = cents;
            this.text = text;
        }
    }

    static final class Account {
        final UUID owner;
        final String name;
        /** Dinheiro na mao, usado nas compras. */
        final long cents;
        /** Poupanca. */
        final long saved;
        /** Ultimo dia em que a poupanca rendeu, ou em que comecou. null = nunca guardou. */
        final LocalDate interestDay;
        /** Do mais novo para o mais antigo. */
        final List<Entry> statement;

        Account(UUID owner, String name, long cents, long saved, LocalDate interestDay, List<Entry> statement) {
            this.owner = owner;
            this.name = name;
            this.cents = cents;
            this.saved = saved;
            this.interestDay = interestDay;
            this.statement = statement;
        }

        long total() {
            return cents + saved;
        }

        Account withName(String newName) {
            return new Account(owner, newName, cents, saved, interestDay, statement);
        }

        /** Novos valores e uma linha no extrato. text null = sem linha. */
        Account with(long newCents, long newSaved, LocalDate newInterestDay, long delta, String text) {
            List<Entry> lines = new ArrayList<>(statement);
            if (text != null) {
                lines.add(0, new Entry(System.currentTimeMillis(), delta, text));
                lines = new ArrayList<>(lines.subList(0, Math.min(lines.size(), STATEMENT_SIZE)));
            }
            return new Account(owner, name, newCents, newSaved, newInterestDay, lines);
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
                String day = data.getProperty("rendimento", "");
                accounts.put(owner, new Account(owner, data.getProperty("nome", "?"),
                        Long.parseLong(data.getProperty("centavos", "")), Long.parseLong(data.getProperty("poupanca", "0")),
                        day.isEmpty() ? null : LocalDate.parse(day), readStatement(data)));
            } catch (IOException | RuntimeException e) {
                unreadable.add(owner);
                plugin.getLogger().log(Level.SEVERE, "Saldo ilegivel, conta bloqueada (arquivo nao alterado): " + file, e);
            }
        }
    }

    private static List<Entry> readStatement(Properties data) {
        List<Entry> lines = new ArrayList<>();
        for (int i = 0; i < STATEMENT_SIZE; i++) {
            String[] parts = data.getProperty("extrato." + i, "").split("\\|", 3);
            if (parts.length == 3) {
                lines.add(new Entry(Long.parseLong(parts[0]), Long.parseLong(parts[1]), parts[2]));
            }
        }
        return lines;
    }

    /** Grava e so entao passa a valer. Lanca IllegalStateException se nao der, e nada muda. */
    private void store(Account account) {
        if (unreadable.contains(account.owner)) {
            throw new IllegalStateException("Conta com arquivo ilegivel: " + account.owner);
        }
        Properties data = new Properties();
        data.setProperty("nome", account.name);
        data.setProperty("centavos", String.valueOf(account.cents));
        data.setProperty("poupanca", String.valueOf(account.saved));
        if (account.interestDay != null) {
            data.setProperty("rendimento", account.interestDay.toString());
        }
        for (int i = 0; i < account.statement.size(); i++) {
            Entry entry = account.statement.get(i);
            data.setProperty("extrato." + i, entry.time + "|" + entry.cents + "|" + entry.text);
        }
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

    /**
     * Cidades, faccoes e lojas de outros plugins tambem abrem contas, como "town-Centro".
     * Elas guardam dinheiro normalmente, mas ficam fora do ranking e do /peconomia.
     */
    static boolean isPlayerName(String name) {
        return name == null || name.equals("?") || name.matches("[.*+]?\\w{1,16}");
    }

    private List<Account> playerAccounts() {
        List<Account> players = new ArrayList<>(accounts.values());
        players.removeIf(account -> !isPlayerName(account.name));
        return players;
    }

    /** Conta que nao e de um jogador, com saldo zero. O id e o que o Bukkit da a um nome desconhecido. */
    synchronized void createForPlugin(String name) {
        UUID id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        store(new Account(id, name, 0L, 0L, null, new ArrayList<>()));
    }

    /** Conta atual ou uma nova com o saldo inicial, que so e gravada na primeira mudanca ou entrada. */
    private Account account(OfflinePlayer player) {
        Account found = accounts.get(player.getUniqueId());
        if (found != null) {
            return found;
        }
        String name = player.getName() == null ? "?" : player.getName();
        long start = unreadable.contains(player.getUniqueId()) || !isPlayerName(name)
                ? 0L : toCents(plugin.settings().startingBalance());
        return new Account(player.getUniqueId(), name, start, 0L, null, new ArrayList<>());
    }

    /** Cria a conta na primeira entrada e mantem o nome atualizado. */
    synchronized void onJoin(OfflinePlayer player) {
        Account account = account(player);
        if (accounts.containsKey(account.owner) && account.name.equals(player.getName())) {
            return;
        }
        try {
            store(account.withName(player.getName()));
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

    /** Soma o dinheiro na mao e a poupanca. */
    synchronized List<Account> richest(int count) {
        List<Account> sorted = playerAccounts();
        sorted.sort((a, b) -> Long.compare(b.total(), a.total()));
        return new ArrayList<>(sorted.subList(0, Math.min(count, sorted.size())));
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

    private static void checkRange(long cents) {
        if (cents < 0 || cents > MAX_CENTS) {
            throw new IllegalStateException("Saldo fora do limite: " + cents);
        }
    }

    private void change(OfflinePlayer player, long newCents, String reason) {
        checkRange(newCents);
        Account account = account(player);
        store(account.with(newCents, account.saved, account.interestDay, newCents - account.cents, reason));
    }

    @Override
    public synchronized double balance(OfflinePlayer player) {
        return account(player).cents / 100.0;
    }

    @Override
    public synchronized void withdraw(OfflinePlayer player, double amount, String reason) {
        change(player, account(player).cents - checkedCents(amount), reason);
    }

    @Override
    public synchronized void deposit(OfflinePlayer player, double amount, String reason) {
        change(player, account(player).cents + checkedCents(amount), reason);
    }

    synchronized void set(OfflinePlayer player, double amount, String reason) {
        change(player, checkedCents(amount), reason);
    }

    /** Se o deposito falhar, a conta de quem pagou volta a ser exatamente a de antes. */
    synchronized void transfer(OfflinePlayer from, OfflinePlayer to, double amount, String fromReason, String toReason) {
        Account before = account(from);
        withdraw(from, amount, fromReason);
        try {
            deposit(to, amount, toReason);
        } catch (RuntimeException e) {
            store(before);
            throw e;
        }
    }

    synchronized List<Entry> statement(OfflinePlayer player) {
        return new ArrayList<>(account(player).statement);
    }

    // ---------------------------------------------------------------- poupanca

    synchronized double saved(OfflinePlayer player) {
        return account(player).saved / 100.0;
    }

    /** saving = da mao para a poupanca; senao, o contrario. Lanca excecao se nao houver o suficiente. */
    synchronized void moveSavings(OfflinePlayer player, double amount, boolean saving, LocalDate today, String reason) {
        long cents = checkedCents(amount);
        Account account = account(player);
        long delta = saving ? -cents : cents;
        checkRange(account.cents + delta);
        checkRange(account.saved - delta);
        // Comecando do zero, o primeiro rendimento e so no dia seguinte.
        LocalDate day = account.saved == 0 || account.interestDay == null ? today : account.interestDay;
        store(account.with(account.cents + delta, account.saved - delta, day, delta, reason));
    }

    /** Rende uma vez por dia, com no maximo maximum por dia. Retorna quanto rendeu agora. */
    synchronized double creditInterest(OfflinePlayer player, LocalDate today, double percent, double maximum, String reason) {
        Account account = accounts.get(player.getUniqueId());
        if (account == null || account.saved <= 0 || account.interestDay == null || !today.isAfter(account.interestDay)) {
            return 0.0;
        }
        long days = Math.min(MAX_INTEREST_DAYS, ChronoUnit.DAYS.between(account.interestDay, today));
        long saved = account.saved;
        for (long day = 0; day < days; day++) {
            long earned = Math.min((long) Math.floor(saved * percent / 100.0), toCents(maximum));
            saved = Math.min(MAX_CENTS, saved + Math.max(0L, earned));
        }
        long earned = saved - account.saved;
        store(account.with(account.cents, saved, today, earned, earned > 0 ? reason : null));
        return earned / 100.0;
    }

    // ---------------------------------------------------------------- todas as contas

    synchronized int accountCount() {
        return playerAccounts().size();
    }

    /** Na mao e na poupanca. */
    synchronized double totalMoney() {
        return totalAfter(cents -> cents, false);
    }

    /** Saldos entre 0 e o maximo. A mesma conta e usada na previa e na mudanca de verdade. */
    private static long clamped(LongUnaryOperator change, long cents) {
        return Math.max(0L, Math.min(MAX_CENTS, change.applyAsLong(cents)));
    }

    /** withSavings: a mudanca vale tambem para a poupanca. */
    synchronized double totalAfter(LongUnaryOperator change, boolean withSavings) {
        long cents = 0;
        for (Account account : playerAccounts()) {
            cents += clamped(change, account.cents) + (withSavings ? clamped(change, account.saved) : account.saved);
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

    /** Troca o dinheiro na mao de cada jogador pelo valor dado. A poupanca fica. Retorna quantas falharam. */
    synchronized int replaceBalances(Map<OfflinePlayer, Double> balances, String reason) {
        int failed = 0;
        for (Map.Entry<OfflinePlayer, Double> entry : balances.entrySet()) {
            try {
                set(entry.getKey(), entry.getValue(), reason);
            } catch (RuntimeException e) {
                failed++;
                plugin.getLogger().log(Level.SEVERE, "Saldo nao trazido: " + entry.getKey().getName(), e);
            }
        }
        return failed;
    }

    /** O valor mais perto que uma conta aceita. */
    double acceptable(double amount) {
        double positive = amount > 0.0 ? Math.min(amount, MAX_CENTS / 100.0) : 0.0; // NaN tambem vira 0
        return isDecimal() ? Math.floor(positive * 100.0 + 0.0001) / 100.0 : Math.floor(positive);
    }

    /** Muda todas as contas de jogadores. Retorna em quantas nao foi possivel gravar; essas ficam como estavam. */
    synchronized int changeAll(LongUnaryOperator change, boolean withSavings, String reason) {
        int failed = 0;
        for (Account account : playerAccounts()) {
            try {
                long cents = clamped(change, account.cents);
                long saved = withSavings ? clamped(change, account.saved) : account.saved;
                store(account.with(cents, saved, account.interestDay, cents + saved - account.total(), reason));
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
