package br.lojaplus;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Contar, tirar e entregar itens, e gravar arquivos com seguranca. */
final class Items {
    static final int STORAGE_SLOTS = 36; // hotbar + mochila, sem armadura

    /** Pares de nomes do mesmo item em versoes diferentes do Minecraft. */
    private static final String[][] RENAMED = {
            {"CHAIN", "IRON_CHAIN"}, {"SCUTE", "TURTLE_SCUTE"}, {"GRASS", "SHORT_GRASS"},
            {"FIREWORK", "FIREWORK_ROCKET"}, {"DISC_FRAGMENT", "DISC_FRAGMENT_5"}};

    private Items() {
    }

    /** null se o item nao existe na versao do servidor, com nenhum dos nomes que ja teve. */
    static Material material(String name) {
        Material found = name.isEmpty() ? null : Material.matchMaterial(name);
        for (int i = 0; found == null && i < RENAMED.length; i++) {
            if (name.equalsIgnoreCase(RENAMED[i][0])) {
                found = Material.matchMaterial(RENAMED[i][1]);
            } else if (name.equalsIgnoreCase(RENAMED[i][1])) {
                found = Material.matchMaterial(RENAMED[i][0]);
            }
        }
        return found;
    }

    static int count(Player player, ItemStack item) {
        int total = 0;
        for (int slot = 0; slot < STORAGE_SLOTS; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack != null && stack.isSimilar(item)) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    /** Um exemplar de cada item diferente que o jogador carrega, na ordem do inventario. */
    static List<ItemStack> distinct(Player player) {
        List<ItemStack> found = new ArrayList<>();
        for (int slot = 0; slot < STORAGE_SLOTS; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack == null || stack.getType() == Material.AIR || found.stream().anyMatch(stack::isSimilar)) {
                continue;
            }
            ItemStack single = stack.clone();
            single.setAmount(1);
            found.add(single);
        }
        return found;
    }

    static void take(Player player, ItemStack item, int amount) {
        for (int slot = 0; slot < STORAGE_SLOTS && amount > 0; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack == null || !stack.isSimilar(item)) {
                continue;
            }
            int removed = Math.min(amount, stack.getAmount());
            amount -= removed;
            if (removed == stack.getAmount()) {
                player.getInventory().setItem(slot, null);
            } else {
                ItemStack rest = stack.clone();
                rest.setAmount(stack.getAmount() - removed);
                player.getInventory().setItem(slot, rest);
            }
        }
        player.saveData(); // loja e inventario gravados juntos: uma queda nao duplica itens
    }

    static int freeSpace(Player player, ItemStack item) {
        int free = 0;
        int max = item.getMaxStackSize();
        for (int slot = 0; slot < STORAGE_SLOTS; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack == null || stack.getType() == Material.AIR) {
                free += max;
            } else if (stack.isSimilar(item)) {
                free += Math.max(0, max - stack.getAmount());
            }
        }
        return free;
    }

    static void give(Player player, ItemStack item, int amount) {
        while (amount > 0) {
            ItemStack stack = item.clone();
            stack.setAmount(Math.min(amount, item.getMaxStackSize()));
            amount -= stack.getAmount();
            // O espaco ja foi conferido; largar no chao e so uma rede de seguranca.
            for (ItemStack left : player.getInventory().addItem(stack).values()) {
                player.getWorld().dropItem(player.getLocation(), left);
            }
        }
        player.saveData();
    }

    /** Como nameOf, mas com iniciais maiusculas: "Diamond Sword". */
    static String titleOf(ItemStack item) {
        String name = nameOf(item);
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return name;
        }
        StringBuilder title = new StringBuilder();
        for (String word : name.split(" ")) {
            title.append(title.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return title.toString();
    }

    static String nameOf(ItemStack item) {
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return item.getItemMeta().getDisplayName();
        }
        return item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** Grava em arquivo temporario e troca: uma queda no meio nao corrompe o original. */
    static void saveSafely(YamlConfiguration yaml, File file) throws IOException {
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        yaml.save(temp); // cria a pasta se preciso
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
