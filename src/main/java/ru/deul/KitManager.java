package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.item.Item;
import cn.nukkit.utils.Config;
import cn.nukkit.utils.ConfigSection;

import java.io.File;
import java.util.*;

public class KitManager {
    private final DeulPlugin plugin;
    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private Config cfg;

    public KitManager(DeulPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        kits.clear();
        cfg = new Config(new File(plugin.getDataFolder(), "kits.yml"), Config.YAML);
        ConfigSection root = cfg.getSection("kits");
        for (String name : root.getKeys(false)) {
            ConfigSection s = root.getSection(name);
            Kit k = new Kit(name);
            ConfigSection inv = s.getSection("items");
            for (String slot : inv.getKeys(false)) {
                Item it = ItemData.read(inv.getSection(slot));
                if (it != null) k.items.put(Integer.parseInt(slot), it);
            }
            ConfigSection ar = s.getSection("armor");
            for (String slot : ar.getKeys(false)) {
                Item it = ItemData.read(ar.getSection(slot));
                int i = Integer.parseInt(slot);
                if (it != null && i >= 0 && i < 4) k.armor[i] = it;
            }
            if (s.exists("offhand")) {
                Item it = ItemData.read(s.getSection("offhand"));
                if (it != null) k.offhand = it;
            }
            kits.put(name.toLowerCase(), k);
        }
    }

    public void save() {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        for (Kit k : kits.values()) m.put(k.name, k.serialize());
        LinkedHashMap<String, Object> root = new LinkedHashMap<>();
        root.put("kits", m);
        cfg.setAll(root);
        cfg.save();
    }

    public Kit get(String name) {
        return name == null ? null : kits.get(name.toLowerCase());
    }

    public Collection<Kit> all() {
        return kits.values();
    }

    /** Создаёт/перезаписывает кит из текущего инвентаря игрока. */
    public Kit saveFrom(String name, Player p) {
        Kit k = new Kit(name);
        for (Map.Entry<Integer, Item> e : p.getInventory().getContents().entrySet()) {
            if (!ItemData.isEmpty(e.getValue())) k.items.put(e.getKey(), e.getValue().clone());
        }
        Item[] ar = p.getInventory().getArmorContents();
        for (int i = 0; i < 4 && i < ar.length; i++) k.armor[i] = ar[i] == null ? Item.get(0) : ar[i].clone();
        Item off = p.getOffhandInventory().getItem(0);
        k.offhand = off == null ? Item.get(0) : off.clone();
        kits.put(name.toLowerCase(), k);
        save();
        return k;
    }

    public boolean delete(String name) {
        boolean r = kits.remove(name.toLowerCase()) != null;
        if (r) save();
        return r;
    }

    public void apply(Player p, Kit k) {
        Map<Integer, Item> c = new HashMap<>();
        for (Map.Entry<Integer, Item> e : k.items.entrySet()) c.put(e.getKey(), e.getValue().clone());
        Item[] ar = new Item[4];
        for (int i = 0; i < 4; i++) ar[i] = k.armor[i].clone();
        p.getInventory().clearAll();
        p.getInventory().setContents(c);
        p.getInventory().setArmorContents(ar);
        p.getOffhandInventory().setItem(0, k.offhand.clone());
        p.getInventory().sendContents(p);
        p.getInventory().sendArmorContents(p);
    }
}
