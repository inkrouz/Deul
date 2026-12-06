package ru.deul.gui;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockID;
import cn.nukkit.inventory.ContainerInventory;
import cn.nukkit.inventory.Inventory;
import cn.nukkit.inventory.InventoryHolder;
import cn.nukkit.inventory.InventoryType;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.network.protocol.BlockEntityDataPacket;
import cn.nukkit.network.protocol.UpdateBlockPacket;
import cn.nukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.nio.ByteOrder;
import java.util.*;
import java.util.function.Consumer;

/**
 * Собственный FakeInventory (двойной сундук).
 * - Каждый вызов openFor работает с НОВЫМ объектом инвентаря.
 * - Повторный onClose (ответ клиента на закрытие) игнорируется.
 * - При переходе окно -> окно фейковые сундуки остаются на месте.
 * - addWindow повторяется до 3 раз, причины пишутся в консоль.
 */
public class FakeInventory extends ContainerInventory {
    private static Plugin plugin;
    public static void init(Plugin p) { plugin = p; }

    private static void log(String s) {
        Server.getInstance().getLogger().info("[Deul] " + s);
    }

    public static class Holder extends Vector3 implements InventoryHolder {
        Inventory inv;
        public Holder() { super(0, 0, 0); }
        @Override public Inventory getInventory() { return inv; }
    }

    private static final class Session {
        final Level level;
        final Vector3[] pos;
        final boolean dbl;
        FakeInventory inv;
        boolean transition;
        Session(Level level, Vector3[] pos, FakeInventory inv, boolean dbl) {
            this.level = level;
            this.pos = pos;
            this.inv = inv;
            this.dbl = dbl;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Integer> TOKENS = new HashMap<>();
    private static final Map<UUID, Long> LAST_CLICK = new HashMap<>();
    private static int tokenCounter = 0;

    private final Holder fakeHolder;
    private final boolean dbl;
    private final String title;
    private final boolean lockAll;
    private final Set<Integer> locked = new HashSet<>();
    private final Map<Integer, Consumer<Player>> handlers = new HashMap<>();
    private final Set<UUID> opened = new HashSet<>();
    private Consumer<Player> closeHook;

    /** Двойной сундук (54 слота). */
    public FakeInventory(String title, boolean lockAll) { this(new Holder(), title, lockAll, true); }

    /** dbl = true: двойной сундук (54), false: одинарный (27). */
    public FakeInventory(String title, boolean lockAll, boolean dbl) { this(new Holder(), title, lockAll, dbl); }

    private FakeInventory(Holder h, String title, boolean lockAll, boolean dbl) {
        super(h, dbl ? InventoryType.DOUBLE_CHEST : InventoryType.CHEST);
        h.inv = this;
        this.dbl = dbl;
        this.fakeHolder = h;
        this.title = title;
        this.lockAll = lockAll;
    }

    // ================= содержимое =================
    public void setButton(int slot, Item it, Consumer<Player> h) {
        setItem(slot, it, false);
        if (h != null) handlers.put(slot, h); else handlers.remove(slot);
    }

    public void reset() {
        handlers.clear();
        for (int i = 0; i < getSize(); i++) clear(i, false);
    }

    public void setCloseHook(Consumer<Player> h) { this.closeHook = h; }
    public boolean isOpenBy(Player p) { return opened.contains(p.getUniqueId()); }

    /** Закрыть все окна игрока (фейковые сундуки при этом возвращаются на место). */
    public static void closeFor(Player p) { closeWindows(p); }

    public void lock(int slot) { locked.add(slot); }
    public void unlock(int slot) { locked.remove(slot); }
    public boolean isLockedSlot(int slot) { return locked.contains(slot); }
    public boolean isLocked(int slot) { return lockAll || locked.contains(slot); }

    /** Клик по кнопке. Двойные срабатывания (тап на телефоне) отсекаются. */
    public void click(Player p, int slot) {
        Consumer<Player> h = handlers.get(slot);
        if (h == null) return;
        long now = System.currentTimeMillis();
        Long last = LAST_CLICK.get(p.getUniqueId());
        if (last != null && now - last < 250) return;
        LAST_CLICK.put(p.getUniqueId(), now);
        try {
            h.accept(p);
        } catch (Throwable t) {
            log("ошибка кнопки меню (слот " + slot + "): " + t);
            t.printStackTrace();
        }
    }

    // ================= служебное =================
    private static void later(int ticks, Runnable r) {
        Server.getInstance().getScheduler().scheduleDelayedTask(plugin, () -> {
            try { r.run(); } catch (Throwable t) { log("error: " + t); t.printStackTrace(); }
        }, ticks);
    }

    private static boolean alive(Player p, int token) {
        if (!p.isOnline()) {
            SESSIONS.remove(p.getUniqueId());
            TOKENS.remove(p.getUniqueId());
            return false;
        }
        return Integer.valueOf(token).equals(TOKENS.get(p.getUniqueId()));
    }

    private static boolean usable(Player p, Session s) {
        return s.level == p.getLevel() && p.distanceSquared(s.pos[0]) <= 36;
    }

    private static void closeWindows(Player p) {
        try { p.removeAllWindows(); } catch (Throwable t) { log("removeAllWindows: " + t); }
    }

    // ================= открытие =================
    public void openFor(Player p) {
        final UUID id = p.getUniqueId();
        final int token = ++tokenCounter;
        TOKENS.put(id, token);
        // из чата ждём дольше (пока закроется экран чата), из меню в меню — быстро
        later(SESSIONS.containsKey(id) ? 1 : 6, () -> {
            if (!alive(p, token)) return;
            Session s = SESSIONS.get(id);

            if (s != null && usable(p, s) && s.dbl == dbl) {
                // ===== переход окно -> окно: сундуки остаются на месте =====
                s.transition = true;
                closeWindows(p);
                later(3, () -> {
                    if (!alive(p, token)) return;
                    if (SESSIONS.get(id) != s) { begin(p, token); return; }
                    place(p, s);                      // обновляем название на тех же сундуках
                    later(4, () -> doOpen(p, s, token, 0));
                });
            } else {
                // ===== полное открытие с нуля =====
                if (s != null) {
                    SESSIONS.remove(id);
                    closeWindows(p);
                    restore(p, s.level, s.pos);
                } else {
                    closeWindows(p);
                }
                later(s != null ? 4 : 1, () -> begin(p, token));
            }
        });
    }

    private void begin(Player p, int token) {
        if (!alive(p, token)) return;
        final UUID id = p.getUniqueId();
        int off = plugin.getConfig().getInt("menu.fake-chest-offset", -3);
        int y = p.getFloorY() + off;
        if (y < 1 || y > 300) y = p.getFloorY() + 3;
        int x = p.getFloorX(), z = p.getFloorZ();

        final Session s = new Session(p.getLevel(),
                dbl ? new Vector3[]{new Vector3(x, y, z), new Vector3(x + 1, y, z)} : new Vector3[]{new Vector3(x, y, z)},
                this, dbl);
        s.transition = true;
        SESSIONS.put(id, s);
        place(p, s);
        later(4, () -> { if (alive(p, token) && SESSIONS.get(id) == s) place(p, s); });
        later(8, () -> doOpen(p, s, token, 0));
    }

    private void doOpen(Player p, Session s, int token, int attempt) {
        final UUID id = p.getUniqueId();
        if (!alive(p, token) || SESSIONS.get(id) != s) return;
        s.inv = this;
        s.transition = true;                 // пока идёт addWindow, onClose не должен трогать сундуки
        int wid = p.addWindow(this);
        if (wid < 0) {
            log("addWindow вернул " + wid + " (попытка " + (attempt + 1) + "/3)");
            if (attempt < 2) {
                place(p, s);
                later(5, () -> doOpen(p, s, token, attempt + 1));
                return;
            }
            SESSIONS.remove(id);
            restore(p, s.level, s.pos);
            return;
        }
        s.transition = false;
        // повторная отправка содержимого (если клиент открыл окно с задержкой)
        later(3, () -> { if (p.isOnline() && opened.contains(id)) sendContents(p); });
        later(8, () -> { if (p.isOnline() && opened.contains(id)) sendContents(p); });
        later(16, () -> { if (p.isOnline() && opened.contains(id)) sendContents(p); });
    }

    private void place(Player p, Session s) {
        int rid = chestRuntimeId(p);
        for (Vector3 v : s.pos) sendBlock(p, v, rid);
        if (s.pos.length > 1) {
            sendTag(p, s.pos[0], s.pos[1], true);
            sendTag(p, s.pos[1], s.pos[0], false);
        } else {
            sendTag(p, s.pos[0], null, true);
        }
    }

    @Override
    public void onOpen(Player who) {
        opened.add(who.getUniqueId());
        Session s = SESSIONS.get(who.getUniqueId());
        if (s != null) {
            fakeHolder.x = s.pos[0].x;
            fakeHolder.y = s.pos[0].y;
            fakeHolder.z = s.pos[0].z;
        } else {
            fakeHolder.x = who.getFloorX();
            fakeHolder.y = who.getFloorY() + 3;
            fakeHolder.z = who.getFloorZ();
        }
        // родной onOpen ContainerInventory сам шлёт ContainerOpenPacket в формате вашей версии MOT
        super.onOpen(who);
    }

    @Override
    public void onClose(Player who) {
        final UUID id = who.getUniqueId();
        // повторный вызов (ответ клиента на закрытие) или окно, которое не успело открыться — игнорируем
        if (!opened.remove(id)) return;
        super.onClose(who);

        if (closeHook != null) {
            try { closeHook.accept(who); } catch (Throwable t) { log("closeHook: " + t); }
        }

        final Session s = SESSIONS.get(id);
        if (s == null || s.inv != this) return;
        if (s.transition) return;               // сейчас откроется следующее окно — сундуки не трогаем
        SESSIONS.remove(id);
        restore(who, s.level, s.pos);
        later(10, () -> {
            if (!who.isOnline()) return;
            Session cur = SESSIONS.get(id);
            if (cur != null && samePos(cur.pos, s.pos)) return;
            restore(who, s.level, s.pos);
        });
    }

    private static boolean samePos(Vector3[] a, Vector3[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++)
            if (a[i].getFloorX() != b[i].getFloorX() || a[i].getFloorY() != b[i].getFloorY()
                    || a[i].getFloorZ() != b[i].getFloorZ()) return false;
        return true;
    }

    // ================= пакеты =================
    private static void sendBlock(Player p, Vector3 v, int rid) {
        UpdateBlockPacket u = new UpdateBlockPacket();
        u.x = v.getFloorX();
        u.y = v.getFloorY();
        u.z = v.getFloorZ();
        u.blockRuntimeId = rid;
        u.flags = UpdateBlockPacket.FLAG_ALL_PRIORITY;
        p.dataPacket(u);
    }

    private void sendTag(Player p, Vector3 v, Vector3 pair, boolean lead) {
        try {
            CompoundTag t = new CompoundTag()
                    .putString("id", "Chest")
                    .putInt("x", v.getFloorX()).putInt("y", v.getFloorY()).putInt("z", v.getFloorZ())
                    .putString("CustomName", title);
            if (pair != null) {
                t.putInt("pairx", pair.getFloorX()).putInt("pairz", pair.getFloorZ())
                        .putBoolean("pairlead", lead);
            }
            BlockEntityDataPacket pk = new BlockEntityDataPacket();
            pk.x = v.getFloorX();
            pk.y = v.getFloorY();
            pk.z = v.getFloorZ();
            pk.namedTag = NBTIO.write(t, ByteOrder.LITTLE_ENDIAN, true);
            p.dataPacket(pk);
        } catch (Exception e) {
            log("sendTag error: " + e);
        }
    }

    /** Возвращает настоящие блоки по тому же каналу, что и фейковые (порядок гарантирован). */
    private static void restore(Player who, Level lv, Vector3[] pos) {
        if (!who.isOnline() || lv == null || who.getLevel() != lv) return;
        boolean fallback = false;
        for (Vector3 v : pos) {
            Integer r = null;
            try { r = runtimeIdOf(lv.getBlock(v), who); } catch (Throwable ignored) { }
            if (r == null) { fallback = true; continue; }
            sendBlock(who, v, r);
        }
        if (fallback) {
            try { lv.sendBlocks(new Player[]{who}, pos); } catch (Throwable ignored) { }
        }
    }

    // ================= runtimeId (подбор под версию MOT) =================
    private static Integer cachedChestRid;

    private static int chestRuntimeId(Player who) {
        if (cachedChestRid != null) return cachedChestRid;
        Integer r = null;
        try { r = runtimeIdOf(Block.get(BlockID.CHEST), who); } catch (Throwable ignored) { }
        if (r == null) {
            StringBuilder sb = new StringBuilder("Не найден runtimeId сундука. Методы блока: ");
            for (Method m : Block.class.getMethods()) {
                String n = m.getName().toLowerCase();
                if (n.contains("runtime") || n.contains("fullid") || n.contains("state"))
                    sb.append(m.getName()).append('(').append(m.getParameterCount()).append(") ");
            }
            log(sb.toString());
            return 0;
        }
        log("runtimeId сундука = " + r);
        cachedChestRid = r;
        return r;
    }

    private static Integer runtimeIdOf(Block b, Player who) {
        // 1) метод на самом блоке
        try {
            for (Method m : b.getClass().getMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType() == int.class
                        && m.getName().toLowerCase().contains("runtimeid"))
                    return (Integer) m.invoke(b);
            }
        } catch (Throwable ignored) { }
        // 2) через объект состояния блока
        try {
            for (String n : new String[]{"getCurrentState", "getBlockState", "getState"}) {
                Method gm;
                try { gm = b.getClass().getMethod(n); } catch (NoSuchMethodException e) { continue; }
                Object st = gm.invoke(b);
                if (st == null) continue;
                for (Method m : st.getClass().getMethods()) {
                    if (m.getParameterCount() == 0 && m.getReturnType() == int.class
                            && m.getName().toLowerCase().contains("runtimeid"))
                        return (Integer) m.invoke(st);
                }
            }
        } catch (Throwable ignored) { }
        // 3) GlobalBlockPalette
        try {
            Class<?> pal = Class.forName("cn.nukkit.level.GlobalBlockPalette");
            int proto = protocolOf(who);
            int id = b.getId(), meta = b.getDamage();
            for (Method m : pal.getMethods()) {
                if (!m.getName().equals("getOrCreateRuntimeId")) continue;
                Class<?>[] t = m.getParameterTypes();
                boolean allInt = true;
                for (Class<?> c : t) if (c != int.class) allInt = false;
                if (!allInt) continue;
                try {
                    Object v = null;
                    if (t.length == 2) v = m.invoke(null, id, meta);
                    else if (t.length == 3) v = m.invoke(null, proto, id, meta);
                    if (v instanceof Integer) return (Integer) v;
                } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static int protocolOf(Player p) {
        try {
            for (String n : new String[]{"getProtocol", "getRealProtocol"}) {
                try { return (Integer) p.getClass().getMethod(n).invoke(p); } catch (NoSuchMethodException ignored) { }
            }
            try { return p.getClass().getField("protocol").getInt(p); } catch (NoSuchFieldException ignored) { }
            return Class.forName("cn.nukkit.network.protocol.ProtocolInfo").getField("CURRENT_PROTOCOL").getInt(null);
        } catch (Throwable e) {
            return Integer.MAX_VALUE;
        }
    }
}