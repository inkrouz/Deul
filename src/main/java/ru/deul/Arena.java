package ru.deul;

import java.util.LinkedHashMap;
import java.util.Map;

/** Арена = шаблон мира (template) + две точки спавна. Для каждой дуэли создаётся копия шаблона. */
public class Arena {
    public final String name;
    public String template;
    public boolean enabled = true;
    public Spawn s1, s2;

    public Arena(String name, String template) {
        this.name = name;
        this.template = template;
    }

    public boolean ready() {
        return enabled && s1 != null && s2 != null;
    }

    public Map<String, Object> serialize() {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("template", template);
        m.put("enabled", enabled);
        if (s1 != null) m.put("spawn1", s1.serialize());
        if (s2 != null) m.put("spawn2", s2.serialize());
        return m;
    }
}
