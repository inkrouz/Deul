package ru.deul;

import cn.nukkit.item.Item;

import java.util.*;

public class Kit {
    public final String name;
    public final Map<Integer, Item> items = new LinkedHashMap<>();
    public final Item[] armor = new Item[]{Item.get(0), Item.get(0), Item.get(0), Item.get(0)};
    public Item offhand = Item.get(0);

    public Kit(String name) {
        this.name = name;
    }

    public Map<String, Object> serialize() {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        LinkedHashMap<String, Object> inv = new LinkedHashMap<>();
        for (Map.Entry<Integer, Item> e : items.entrySet()) {
            if (!ItemData.isEmpty(e.getValue())) inv.put(String.valueOf(e.getKey()), ItemData.write(e.getValue()));
        }
        m.put("items", inv);
        LinkedHashMap<String, Object> ar = new LinkedHashMap<>();
        for (int i = 0; i < 4; i++) {
            if (!ItemData.isEmpty(armor[i])) ar.put(String.valueOf(i), ItemData.write(armor[i]));
        }
        m.put("armor", ar);
        if (!ItemData.isEmpty(offhand)) m.put("offhand", ItemData.write(offhand));
        return m;
    }
}
