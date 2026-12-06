package ru.deul;

import cn.nukkit.level.Level;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class Duel {
    public enum State { PREPARING, COUNTDOWN, ACTIVE, ENDING }

    public final String id;
    public final Arena arena;
    public final Kit kit;            // null = своя экипировка
    public final String modeId;
    public final UUID a, b;
    public final String nameA, nameB;

    public String worldName;
    public Level level;
    public State state = State.PREPARING;
    public int countdown;            // секунд до начала боя
    public int total;                // сколько всего секунд длится подготовка
    public boolean mapReady;         // копия карты создана и загружена
    public long createdMillis;
    public int endLeft;
    public int endTotal;
    public long startMillis;
    public boolean aborted;
    public UUID winner;
    public final Map<UUID, Snapshot> snapshots = new HashMap<>();
    public final Map<UUID, Long> bars = new HashMap<>();   // id боссбаров игроков

    public Duel(String id, Arena arena, Kit kit, String modeId, UUID a, String nameA, UUID b, String nameB) {
        this.id = id;
        this.arena = arena;
        this.kit = kit;
        this.modeId = modeId;
        this.a = a; this.nameA = nameA;
        this.b = b; this.nameB = nameB;
    }

    public UUID other(UUID u) {
        return u.equals(a) ? b : a;
    }

    public String loadoutName() {
        return kit == null ? "Своя экипировка" : kit.name;
    }
}
