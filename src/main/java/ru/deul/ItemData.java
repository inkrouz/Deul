package ru.deul;

import cn.nukkit.item.Item;
import cn.nukkit.utils.ConfigSection;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** Сохранение предмета в yml вместе с NBT (имя, лор, зачарования, кастомные предметы). */
public final class ItemData {
    private ItemData() {}

    public static Map<String, Object> write(Item it) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("item", it.getNamespaceId());
        if (it.getDamage() > 0) m.put("meta", it.getDamage());
        m.put("count", it.getCount());
        if (it.hasCompoundTag()) m.put("nbt", Base64.getEncoder().encodeToString(it.getCompoundTag()));
        return m;
    }

    public static Item read(ConfigSection s) {
        try {
            String id = s.getString("item", "");
            if (id.isEmpty()) return null;
            int meta = s.getInt("meta", 0);
            Item it = Item.fromString(meta > 0 ? id + ":" + meta : id);
            if (it == null || it.getId() == 0) return null;
            it.setCount(Math.max(1, s.getInt("count", 1)));
            String nbt = s.getString("nbt", "");
            if (!nbt.isEmpty()) it.setCompoundTag(Base64.getDecoder().decode(nbt));
            return it;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isEmpty(Item it) {
        return it == null || it.getId() == 0 || it.getCount() <= 0;
    }
}
