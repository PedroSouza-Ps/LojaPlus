package br.lojaplus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

/** A loja de um jogador. So guarda dados; as regras ficam em Market. */
final class PlayerShop {
    /** Um anuncio: o item modelo (quantidade 1), o preco por unidade e o estoque. */
    static final class Offer {
        final int id;
        final ItemStack item;
        final double price;
        int stock;

        Offer(int id, ItemStack item, double price, int stock) {
            this.id = id;
            this.item = item.clone();
            this.item.setAmount(1);
            this.price = price;
            this.stock = stock;
        }
    }

    /** Itens que a equipe tirou da loja e o dono ainda nao pegou com /precolher. */
    static final class Returned {
        final ItemStack item;
        int amount;

        Returned(ItemStack item, int amount) {
            this.item = item;
            this.amount = amount;
        }
    }

    final UUID owner;
    String ownerName;
    /** Ids nunca sao reaproveitados: um menu aberto nao pode comprar outro item por engano. */
    int nextId = 1;
    /** Vendas que a economia nao conseguiu pagar com o dono offline. */
    double pending;
    /** Sem loja aberta: o arquivo so existe por causa de bloqueio, devolucao ou valor pendente. */
    boolean closed;
    /** A equipe impediu este jogador de vender. */
    boolean blocked;
    final List<Returned> returns = new ArrayList<>();
    final Map<Integer, Offer> offers = new TreeMap<>();

    PlayerShop(UUID owner, String ownerName) {
        this.owner = owner;
        this.ownerName = ownerName;
    }

    boolean isEmptyRecord() {
        return closed && !blocked && returns.isEmpty() && pending <= 0.0;
    }

    YamlConfiguration toYaml() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("dono", owner.toString());
        yaml.set("nome", ownerName);
        yaml.set("proximo-id", nextId);
        yaml.set("pendente", pending);
        yaml.set("fechada", closed);
        yaml.set("bloqueada", blocked);
        for (int i = 0; i < returns.size(); i++) {
            yaml.set("devolucoes." + i + ".quantidade", returns.get(i).amount);
            yaml.set("devolucoes." + i + ".item", returns.get(i).item);
        }
        for (Offer offer : offers.values()) {
            String path = "itens." + offer.id + ".";
            yaml.set(path + "preco", offer.price);
            yaml.set(path + "estoque", offer.stock);
            yaml.set(path + "item", offer.item);
        }
        return yaml;
    }

    static PlayerShop fromYaml(YamlConfiguration yaml) throws InvalidConfigurationException {
        try {
            PlayerShop shop = new PlayerShop(UUID.fromString(yaml.getString("dono", "")), yaml.getString("nome", "?"));
            shop.nextId = yaml.getInt("proximo-id", 1);
            shop.pending = yaml.getDouble("pendente", 0.0);
            shop.closed = yaml.getBoolean("fechada", false);
            shop.blocked = yaml.getBoolean("bloqueada", false);
            ConfigurationSection returned = yaml.getConfigurationSection("devolucoes");
            if (returned != null) {
                for (String key : returned.getKeys(false)) {
                    ItemStack item = returned.getItemStack(key + ".item");
                    if (item == null) {
                        throw new InvalidConfigurationException("Devolucao " + key + " nao pode ser lida");
                    }
                    shop.returns.add(new Returned(item, returned.getInt(key + ".quantidade", 0)));
                }
            }
            ConfigurationSection items = yaml.getConfigurationSection("itens");
            if (items != null) {
                for (String key : items.getKeys(false)) {
                    ItemStack item = items.getItemStack(key + ".item");
                    if (item == null) {
                        throw new InvalidConfigurationException("Item " + key + " nao pode ser lido");
                    }
                    int id = Integer.parseInt(key);
                    shop.offers.put(id, new Offer(id, item,
                            items.getDouble(key + ".preco", 0.0), items.getInt(key + ".estoque", 0)));
                    shop.nextId = Math.max(shop.nextId, id + 1);
                }
            }
            return shop;
        } catch (IllegalArgumentException e) {
            throw new InvalidConfigurationException("Dados invalidos: " + e.getMessage());
        }
    }
}
