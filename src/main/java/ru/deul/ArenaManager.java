package ru.deul;

import cn.nukkit.utils.Config;
import cn.nukkit.utils.ConfigSection;

import java.io.File;
import java.util.*;

public class ArenaManager {
    private final DeulPlugin plugin;
    private final Map<String, Arena> arenas = new LinkedHashMap<>();
    private Config cfg;
    private final Random rnd = new Random();

    public ArenaManager(DeulPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        arenas.clear();
        cfg = new Config(new File(plugin.getDataFolder(), "arenas.yml"), Config.YAML);
        ConfigSection root = cfg.getSection("arenas");
        for (String name : root.getKeys(false)) {
            ConfigSection s = root.getSection(name);
            Arena a = new Arena(name, s.getString("template", name));
            a.enabled = s.getBoolean("enabled", true);
            a.s1 = readSpawn(s, "spawn1");
            a.s2 = readSpawn(s, "spawn2");
            arenas.put(name.toLowerCase(), a);
        }
    }

    private Spawn readSpawn(ConfigSection s, String key) {
        if (!s.exists(key)) return null;
        ConfigSection p = s.getSection(key);
        return new Spawn(p.getDouble("x"), p.getDouble("y"), p.getDouble("z"), p.getDouble("yaw"), p.getDouble("pitch"));
    }

    public void save() {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        for (Arena a : arenas.values()) m.put(a.name, a.serialize());
        LinkedHashMap<String, Object> root = new LinkedHashMap<>();
        root.put("arenas", m);
        cfg.setAll(root);
        cfg.save();
    }

    public Arena get(String name) {
        return name == null ? null : arenas.get(name.toLowerCase());
    }

    public Collection<Arena> all() {
        return arenas.values();
    }

    public Arena create(String name, String template) {
        Arena a = new Arena(name, template);
        arenas.put(name.toLowerCase(), a);
        save();
        return a;
    }

    public boolean delete(String name) {
        boolean r = arenas.remove(name.toLowerCase()) != null;
        if (r) save();
        return r;
    }

    public List<Arena> ready() {
        List<Arena> l = new ArrayList<>();
        for (Arena a : arenas.values()) if (a.ready()) l.add(a);
        return l;
    }

    public Arena random() {
        List<Arena> l = ready();
        return l.isEmpty() ? null : l.get(rnd.nextInt(l.size()));
    }
}
