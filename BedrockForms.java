package br.lojaplus;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.bukkit.entity.Player;
import org.geysermc.cumulus.form.CustomForm;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.cumulus.util.FormImage;
import org.geysermc.floodgate.api.FloodgateApi;

/** So e carregada quando o Floodgate esta ligado neste servidor. */
final class BedrockForms implements FormSender {
    @Override
    public boolean isBedrock(UUID player) {
        return FloodgateApi.getInstance().isFloodgatePlayer(player);
    }

    @Override
    public void buttons(Player player, String title, String content, List<Button> buttons, IntConsumer clicked,
                        Runnable closed) {
        SimpleForm.Builder form = SimpleForm.builder().title(title).content(content);
        for (Button button : buttons) {
            if (button.image == null) {
                form.button(button.text);
            } else {
                form.button(button.text, FormImage.Type.PATH, button.image);
            }
        }
        form.closedOrInvalidResultHandler(closed);
        form.validResultHandler(response -> clicked.accept(response.clickedButtonId()));
        FloodgateApi.getInstance().sendForm(player.getUniqueId(), form.build());
    }

    @Override
    public void input(Player player, String title, String label, String initial, Consumer<String> answered,
                      Runnable closed) {
        CustomForm.Builder form = CustomForm.builder().title(title).input(label, initial, initial);
        form.closedOrInvalidResultHandler(closed);
        form.validResultHandler(response -> {
            String text = response.asInput(0);
            answered.accept(text == null ? "" : text);
        });
        FloodgateApi.getInstance().sendForm(player.getUniqueId(), form.build());
    }
}
