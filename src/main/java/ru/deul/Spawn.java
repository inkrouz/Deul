package ru.deul;

import cn.nukkit.level.Level;
import cn.nukkit.level.Location;

import java.util.LinkedHashMap;
import java.util.Map;

public class Spawn {
    public double x, y, z, yaw, pitch;

    public Spawn() {}

    public Spawn(double x, double y, double z, double yaw, double pitch) {
        this.x = x; this.y = y; this.z = z; this.yaw = yaw; this.pitch = pitch;
    }

    public Location at(Level level) {
        return new Location(x, y, z, yaw, pitch, level);
    }

    public Map<String, Object> serialize() {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("x", x); m.put("y", y); m.put("z", z); m.put("yaw", yaw); m.put("pitch", pitch);
        return m;
    }
}
