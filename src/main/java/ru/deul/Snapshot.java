package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.item.Item;
import cn.nukkit.level.Location;

import java.util.HashMap;
import java.util.Map;

/** Состояние игрока до дуэли: инвентарь, броня, режим игры, место. */
public class Snapshot {
    public final Map<Integer, Item> contents = new HashMap<>();
    public final Item[] armor = new Item[4];
    public Item offhand;
    public int gamemode;
    public Location location;

    public static Snapshot take(Player p) {
        Snapshot s = new Snapshot();
        for (Map.Entry<Integer, Item> e : p.getInventory().getContents().entrySet()) {
            if (!ItemData.isEmpty(e.getValue())) s.contents.put(e.getKey(), e.getValue().clone());
        }
        Item[] ar = p.getInventory().getArmorContents();
        for (int i = 0; i < 4; i++) s.armor[i] = i < ar.length && ar[i] != null ? ar[i].clone() : Item.get(0);
        Item off = p.getOffhandInventory().getItem(0);
        s.offhand = off == null ? Item.get(0) : off.clone();
        s.gamemode = p.getGamemode();
        s.location = p.getLocation();
        return s;
    }

    public void restoreInventory(Player p) {
        p.getInventory().clearAll();
        p.getInventory().setContents(new HashMap<>(contents));
        p.getInventory().setArmorContents(armor);
        p.getOffhandInventory().setItem(0, offhand);
        p.getInventory().sendContents(p);
        p.getInventory().sendArmorContents(p);
    }
}
