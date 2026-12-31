package br.lojaplus;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.bukkit.entity.Player;

/**
 * Formularios nativos do Bedrock. Existe para o resto do plugin nao depender do Floodgate.
 * As respostas podem chegar fora da thread principal; quem chama precisa voltar para ela.
 */
interface FormSender {
    final class Button {
        final String text;
        /** Caminho de textura do Bedrock, ou null. */
        final String image;

        Button(String text, String image) {
            this.text = text;
            this.image = image;
        }
    }

    boolean isBedrock(UUID player);

    void buttons(Player player, String title, String content, List<Button> buttons, IntConsumer clicked, Runnable closed);

    void input(Player player, String title, String label, String initial, Consumer<String> answered, Runnable closed);
}
