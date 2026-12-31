package br.lojaplus;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.logging.Level;

/** Registro das transacoes, um arquivo de texto por dia em plugins/LojaPlus/historico. */
final class History {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final LojaPlus plugin;

    History(LojaPlus plugin) {
        this.plugin = plugin;
    }

    void record(String line) {
        LocalDateTime now = LocalDateTime.now(plugin.settings().zone());
        Path file = new File(plugin.getDataFolder(), "historico/" + now.toLocalDate() + ".log").toPath();
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, Collections.singletonList(TIME.format(now) + " " + line), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Falha ao gravar o historico: " + line, e);
        }
    }
}
