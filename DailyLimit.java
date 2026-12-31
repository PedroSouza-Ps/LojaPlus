package br.lojaplus;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/**
 * Quanto cada jogador ja ganhou vendendo hoje, por moeda.
 * Nao depende do Bukkit, por isso da para testar isoladamente.
 */
final class DailyLimit {
    private static final double ROUNDING = 1.0e-6;

    private final Map<String, Double> earned = new HashMap<>();
    private Clock clock;
    private LocalDate day;

    DailyLimit(ZoneId zone) {
        this(Clock.system(zone));
    }

    DailyLimit(Clock clock) {
        this.clock = clock;
        this.day = LocalDate.now(clock);
    }

    synchronized void setZone(ZoneId zone) {
        clock = clock.withZone(zone);
    }

    synchronized double used(UUID player, String currency) {
        rollover();
        return earned.getOrDefault(key(player, currency), 0.0);
    }

    synchronized boolean fits(UUID player, String currency, double amount, double limit) {
        return used(player, currency) + amount <= limit + ROUNDING;
    }

    synchronized void add(UUID player, String currency, double amount) {
        rollover();
        earned.merge(key(player, currency), amount, Double::sum);
    }

    synchronized void load(File file) throws IOException {
        if (!file.exists()) {
            return;
        }
        Properties data = new Properties();
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            data.load(reader);
        }
        if (!day.toString().equals(data.getProperty("dia"))) {
            return; // arquivo de outro dia: comeca zerado
        }
        Map<String, Double> loaded = new HashMap<>();
        for (String name : data.stringPropertyNames()) {
            if (!name.equals("dia")) {
                loaded.put(name, Double.parseDouble(data.getProperty(name)));
            }
        }
        earned.putAll(loaded);
    }

    synchronized void save(File file) throws IOException {
        rollover();
        Properties data = new Properties();
        data.setProperty("dia", day.toString());
        earned.forEach((name, value) -> data.setProperty(name, value.toString()));
        Files.createDirectories(file.getParentFile().toPath());
        // Grava em arquivo temporario e troca: uma queda no meio nao corrompe os dados.
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temp.toPath(), StandardCharsets.UTF_8)) {
            data.store(writer, "Ganhos de hoje por jogador e moeda");
        }
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private void rollover() {
        LocalDate today = LocalDate.now(clock);
        if (!today.equals(day)) {
            day = today;
            earned.clear();
        }
    }

    private static String key(UUID player, String currency) {
        return player + "|" + currency;
    }
}
