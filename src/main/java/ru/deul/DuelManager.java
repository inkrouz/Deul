package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.level.Level;
import cn.nukkit.item.Item;
import cn.nukkit.level.Location;
import cn.nukkit.scheduler.Task;
import cn.nukkit.utils.Config;

import java.io.File;
import java.util.*;

public class DuelManager {

    public static class Request {
        public UUID from;
        public String fromName;
        public String arena;   // null = случайная
        public String kit;     // null = своя экипировка
        public String mode;
        public long expires;
    }

    public static class QueueEntry {
        public String kit;
        public String mode;
    }

    private final DeulPlugin plugin;
    private final Map<UUID, Duel> byPlayer = new HashMap<>();
    private final Map<String, Duel> duels = new LinkedHashMap<>();
    private final Map<String, DuelMode> modes = new LinkedHashMap<>();
    private final Map<UUID, LinkedHashMap<UUID, Request>> requests = new HashMap<>();   // кому -> (от кого -> вызов)
    private final LinkedHashMap<UUID, String> kitQueue = new LinkedHashMap<>();          // игрок -> кит, на котором он ждёт вызова
    private final LinkedHashMap<UUID, QueueEntry> queue = new LinkedHashMap<>();
    private final Random rnd = new Random();
    private int counter = 0;

    public DuelManager(DeulPlugin plugin) {
        this.plugin = plugin;
        registerMode(new DuelMode() {
            @Override
            public String getId() { return "classic"; }

            @Override
            public String getDisplayName() { return "Классика"; }
        });
    }

    // ===================== режимы =====================

    public void registerMode(DuelMode mode) {
        modes.put(mode.getId().toLowerCase(), mode);
    }

    public Collection<DuelMode> getModes() {
        return modes.values();
    }

    public DuelMode getMode(String id) {
        DuelMode m = id == null ? null : modes.get(id.toLowerCase());
        if (m != null) return m;
        m = modes.get(plugin.getConfig().getString("settings.default-mode", "classic").toLowerCase());
        return m != null ? m : modes.values().iterator().next();
    }

    // ===================== утилиты =====================

    private Server srv() { return plugin.getServer(); }

    private Player pl(UUID id) {
        for (Player p : srv().getOnlinePlayers().values()) {
            if (p.getUniqueId().equals(id)) return p;
        }
        return null;
    }

    private Config cfg() { return plugin.getConfig(); }

    private File worldsDir() { return new File(srv().getDataPath(), "worlds"); }

    public Duel getDuel(Player p) { return byPlayer.get(p.getUniqueId()); }

    public boolean inDuel(Player p) { return byPlayer.containsKey(p.getUniqueId()); }

    public Collection<Duel> getDuels() { return duels.values(); }

    /** Мир — копия арены для дуэли. */
    public boolean isDuelLevel(Level l) { return l != null && l.getFolderName().startsWith("duel_"); }

    public Location getLobby() {
        if (!cfg().exists("lobby.world")) return null;
        String w = cfg().getString("lobby.world");
        Level l = srv().getLevelByName(w);
        if (l == null && srv().loadLevel(w)) l = srv().getLevelByName(w);
        if (l == null) return null;
        return new Location(cfg().getDouble("lobby.x"), cfg().getDouble("lobby.y"), cfg().getDouble("lobby.z"),
                cfg().getDouble("lobby.yaw"), cfg().getDouble("lobby.pitch"), l);
    }

    public void setLobby(Player p) {
        cfg().set("lobby.world", p.getLevel().getFolderName());
        cfg().set("lobby.x", p.getX());
        cfg().set("lobby.y", p.getY());
        cfg().set("lobby.z", p.getZ());
        cfg().set("lobby.yaw", p.getYaw());
        cfg().set("lobby.pitch", p.getPitch());
        cfg().save();
    }

    public static String c(String s) {
        return s.replace('&', '§');
    }

    // ===================== вызовы =====================

    public String sendRequest(Player from, Player to, String arena, String kit, String mode) {
        if (from.getUniqueId().equals(to.getUniqueId())) return "Нельзя вызвать самого себя.";
        if (inDuel(from)) return "Ты уже в дуэли.";
        if (inDuel(to)) return to.getName() + " уже в дуэли.";
        if (kit != null && plugin.getKits().get(kit) == null) return "Кит не найден: " + kit;
        if (arena != null && plugin.getArenas().get(arena) == null) return "Арена не найдена: " + arena;
        if (plugin.getArenas().ready().isEmpty()) return "Нет готовых арен.";
        int timeout = cfg().getInt("settings.request-timeout", 30);
        Request r = new Request();
        r.from = from.getUniqueId();
        r.fromName = from.getName();
        r.arena = arena;
        r.kit = kit;
        r.mode = mode;
        r.expires = System.currentTimeMillis() + timeout * 1000L;
        requests.computeIfAbsent(to.getUniqueId(), k -> new LinkedHashMap<>()).put(from.getUniqueId(), r);
        to.sendMessage("§6[Дуэль] §e" + from.getName() + " §7вызывает тебя на дуэль. Экипировка: §f"
                + (kit == null ? "своя" : kit) + "§7.");
        to.sendMessage("§6[Дуэль] §a/duel accept " + from.getName() + " §7— принять, §c/duel deny " + from.getName()
                + " §7— отклонить §8(" + timeout + " сек)");
        if (kit != null) to.sendMessage("§6[Дуэль] §7Или открой меню: §f/duel kit");
        return null;
    }

    /** Актуальные входящие вызовы (старые → новые), просроченные удаляются. */
    public List<Request> getRequests(Player to) {
        LinkedHashMap<UUID, Request> m = requests.get(to.getUniqueId());
        List<Request> out = new ArrayList<>();
        if (m == null) return out;
        long now = System.currentTimeMillis();
        for (Iterator<Request> it = m.values().iterator(); it.hasNext(); ) {
            Request r = it.next();
            Player f = pl(r.from);
            if (r.expires < now || f == null || !f.isOnline() || inDuel(f)) it.remove();
            else out.add(r);
        }
        if (m.isEmpty()) requests.remove(to.getUniqueId());
        return out;
    }

    public Request getRequestFrom(Player to, UUID from) {
        for (Request r : getRequests(to)) if (r.from.equals(from)) return r;
        return null;
    }

    /** Последний входящий вызов. */
    public Request getRequest(Player to) {
        List<Request> l = getRequests(to);
        return l.isEmpty() ? null : l.get(l.size() - 1);
    }

    public String accept(Player to) {
        Request r = getRequest(to);
        if (r == null) return "Нет активных вызовов.";
        return acceptFrom(to, r.from);
    }

    public String acceptFrom(Player to, UUID fromId) {
        Request r = getRequestFrom(to, fromId);
        if (r == null) return "Вызов уже недействителен.";
        LinkedHashMap<UUID, Request> m = requests.get(to.getUniqueId());
        if (m != null) m.remove(fromId);
        Player from = pl(r.from);
        if (from == null || !from.isOnline()) return "Игрок вышел.";
        Arena arena = r.arena == null ? null : plugin.getArenas().get(r.arena);
        Kit kit = r.kit == null ? null : plugin.getKits().get(r.kit);
        return start(from, to, arena, kit, r.mode);
    }

    public void deny(Player to) {
        Request r = getRequest(to);
        if (r != null) denyFrom(to, r.from);
    }

    public void denyFrom(Player to, UUID fromId) {
        LinkedHashMap<UUID, Request> m = requests.get(to.getUniqueId());
        Request r = m == null ? null : m.remove(fromId);
        if (m != null && m.isEmpty()) requests.remove(to.getUniqueId());
        if (r == null) return;
        Player from = pl(r.from);
        if (from != null) from.sendMessage("§6[Дуэль] §c" + to.getName() + " отклонил вызов.");
        to.sendMessage("§6[Дуэль] §7Вызов отклонён.");
    }

    private void removeRequestsFrom(UUID from) {
        for (Iterator<LinkedHashMap<UUID, Request>> it = requests.values().iterator(); it.hasNext(); ) {
            LinkedHashMap<UUID, Request> m = it.next();
            m.remove(from);
            if (m.isEmpty()) it.remove();
        }
    }

    // ===================== очередь =====================

    public boolean inQueue(Player p) { return queue.containsKey(p.getUniqueId()); }

    public String joinQueue(Player p, String kit, String mode) {
        if (inDuel(p)) return "Ты уже в дуэли.";
        if (kit != null && plugin.getKits().get(kit) == null) return "Кит не найден: " + kit;
        for (Map.Entry<UUID, QueueEntry> e : new ArrayList<>(queue.entrySet())) {
            QueueEntry q = e.getValue();
            Player o = pl(e.getKey());
            if (o == null || !o.isOnline() || inDuel(o)) {
                queue.remove(e.getKey());
                continue;
            }
            if (Objects.equals(q.kit, kit) && Objects.equals(q.mode, mode)) {
                queue.remove(e.getKey());
                return start(o, p, null, kit == null ? null : plugin.getKits().get(kit), mode);
            }
        }
        QueueEntry q = new QueueEntry();
        q.kit = kit;
        q.mode = mode;
        queue.put(p.getUniqueId(), q);
        p.sendMessage("§6[Дуэль] §7Ты в очереди (§f" + (kit == null ? "своя экипировка" : kit) + "§7). Выйти: §c/duel leave");
        return null;
    }

    public boolean leaveQueue(Player p) {
        boolean a = queue.remove(p.getUniqueId()) != null;
        boolean b = kitQueue.remove(p.getUniqueId()) != null;
        return a || b;
    }

    // ----- очередь на кит (меню /duel kit) -----

    public String joinKitQueue(Player p, String kit) {
        if (inDuel(p)) return "Ты уже в дуэли.";
        Kit k = plugin.getKits().get(kit);
        if (k == null) return "Кит не найден: " + kit;
        kitQueue.remove(p.getUniqueId());
        kitQueue.put(p.getUniqueId(), k.name);
        return null;
    }

    private boolean validQueued(Map.Entry<UUID, String> e) {
        Player o = pl(e.getKey());
        return o != null && o.isOnline() && !inDuel(o);
    }

    /** Игроки в очереди на кит (без self). */
    public List<Player> kitQueue(String kit, Player self) {
        List<Player> out = new ArrayList<>();
        for (Iterator<Map.Entry<UUID, String>> it = kitQueue.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, String> e = it.next();
            if (!validQueued(e)) {
                it.remove();
                continue;
            }
            if (!e.getValue().equalsIgnoreCase(kit)) continue;
            if (self != null && e.getKey().equals(self.getUniqueId())) continue;
            out.add(pl(e.getKey()));
        }
        return out;
    }

    public int queueCount(String kit, Player self) {
        return kitQueue(kit, self).size();
    }

    // ===================== запуск дуэли =====================

    /** Создаёт копию арены и запускает дуэль. Возвращает текст ошибки или null. */
    public String start(final Player a, final Player b, Arena arena, Kit kit, String modeId) {
        if (inDuel(a) || inDuel(b)) return "Игрок уже в дуэли.";
        if (arena == null) arena = plugin.getArenas().random();
        if (arena == null) return "Нет готовых арен (нужны мир и две точки спавна).";
        if (!arena.ready()) return "Арена " + arena.name + " не готова.";
        File src = new File(worldsDir(), arena.template);
        if (!src.isDirectory()) return "Папка мира-шаблона не найдена: " + arena.template;
        if (duels.size() >= cfg().getInt("settings.max-active-duels", 20)) return "Сейчас слишком много дуэлей, попробуй позже.";

        final Duel d = new Duel(String.valueOf(++counter), arena, kit, getMode(modeId).getId(),
                a.getUniqueId(), a.getName(), b.getUniqueId(), b.getName());
        d.worldName = "duel_" + arena.name.toLowerCase() + "_" + d.id + "_" + (System.currentTimeMillis() % 100000);
        d.total = Math.max(5, cfg().getInt("settings.prepare-seconds", 15));
        d.countdown = d.total;
        d.createdMillis = System.currentTimeMillis();
        duels.put(d.id, d);
        byPlayer.put(a.getUniqueId(), d);
        byPlayer.put(b.getUniqueId(), d);
        queue.remove(a.getUniqueId());
        queue.remove(b.getUniqueId());
        kitQueue.remove(a.getUniqueId());
        kitQueue.remove(b.getUniqueId());
        requests.remove(a.getUniqueId());
        requests.remove(b.getUniqueId());
        removeRequestsFrom(a.getUniqueId());
        removeRequestsFrom(b.getUniqueId());
        plugin.getMenus().forget(a);
        plugin.getMenus().forget(b);

        String text = barText(d);
        d.bars.put(d.a, a.createBossBar(text, 100));
        d.bars.put(d.b, b.createBossBar(text, 100));

        Level t = srv().getLevelByName(arena.template);
        if (t != null) t.save(true);

        final File dst = new File(worldsDir(), d.worldName);
        final File source = src;
        Thread th = new Thread(() -> {
            boolean ok;
            try {
                WorldCopier.copy(source, dst);
                ok = true;
            } catch (Exception e) {
                plugin.getLogger().error("Не удалось скопировать мир " + source.getName() + ": " + e.getMessage());
                ok = false;
            }
            final boolean res = ok;
            srv().getScheduler().scheduleTask(plugin, () -> onCopied(d, res));
        }, "Deul-WorldCopy");
        th.setDaemon(true);
        th.start();
        return null;
    }

    /** Копия готова: загружаем мир и чанки спавнов. Телепорт — позже, из tick(). */
    private void onCopied(Duel d, boolean ok) {
        Player a = pl(d.a);
        Player b = pl(d.b);
        if (!ok || d.aborted || a == null || b == null || !a.isOnline() || !b.isOnline()) {
            if (!d.aborted) abortPrepare(d, ok ? "Игрок вышел." : "Ошибка создания арены.");
            deleteWorldAsync(d.worldName);
            return;
        }
        if (!srv().loadLevel(d.worldName)) {
            abortPrepare(d, "Не удалось загрузить копию арены.");
            deleteWorldAsync(d.worldName);
            return;
        }
        d.level = srv().getLevelByName(d.worldName);
        if (d.level == null) {
            abortPrepare(d, "Копия арены не загрузилась.");
            deleteWorldAsync(d.worldName);
            return;
        }
        preload(d.level, d.arena.s1);
        preload(d.level, d.arena.s2);
        d.mapReady = true;
    }

    private void preload(Level lv, Spawn sp) {
        int cx = (int) Math.floor(sp.x) >> 4;
        int cz = (int) Math.floor(sp.z) >> 4;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                try {
                    lv.loadChunk(cx + dx, cz + dz, true);
                } catch (Throwable ignored) { }
            }
        }
    }

    /** Телепорт обоих на копию. false — дуэль отменена. */
    private boolean teleportPlayers(Duel d) {
        Player a = pl(d.a);
        Player b = pl(d.b);
        if (a == null || b == null || !a.isOnline() || !b.isOnline()) {
            abortPrepare(d, "Игрок вышел.");
            discardWorld(d);
            return false;
        }
        preload(d.level, d.arena.s1);
        preload(d.level, d.arena.s2);
        if (!d.snapshots.containsKey(d.a)) d.snapshots.put(d.a, Snapshot.take(a));
        if (!d.snapshots.containsKey(d.b)) d.snapshots.put(d.b, Snapshot.take(b));
        Player failed = null;
        if (!tp(a, d.arena.s1.at(d.level))) failed = a;
        else if (!tp(b, d.arena.s2.at(d.level))) failed = b;
        if (failed != null) {
            plugin.getLogger().warning("Дуэль " + d.id + ": не удалось телепортировать " + failed.getName()
                    + " на арену " + d.arena.name + ". Телепорт отменён другим плагином или мировой границей, "
                    + "либо спавн вне границы мира.");
            for (UUID u : new UUID[]{d.a, d.b}) {
                Player p = pl(u);
                if (p != null && d.snapshots.containsKey(u)) restore(p, d);
            }
            abortPrepare(d, "Не удалось телепортировать на арену. Сообщи админу.");
            discardWorld(d);
            return false;
        }
        prepare(a, d);
        prepare(b, d);
        String info = "§6[Дуэль] §e" + d.nameA + " §7vs §e" + d.nameB + " §8| §7Карта: §f" + d.arena.name
                + " §8| §7Экипировка: §f" + d.loadoutName();
        a.sendMessage(info);
        b.sendMessage(info);
        return true;
    }

    private boolean tp(Player p, Location loc) {
        boolean r;
        try {
            r = p.teleport(loc, PlayerTeleportEvent.TeleportCause.PLUGIN);
        } catch (Throwable t) {
            plugin.getLogger().error("Ошибка телепорта " + p.getName() + ": " + t);
            return false;
        }
        if (!r || p.getLevel() != loc.getLevel()) {
            plugin.getLogger().warning("Телепорт " + p.getName() + " не удался (результат: " + r + ", цель: "
                    + loc.getLevel().getFolderName() + " " + (int) loc.x + " " + (int) loc.y + " " + (int) loc.z
                    + ", сейчас в мире: " + p.getLevel().getFolderName() + ")");
            return false;
        }
        return true;
    }

    private void abortPrepare(Duel d, String reason) {
        removeBars(d);
        for (UUID u : new UUID[]{d.a, d.b}) {
            byPlayer.remove(u);
            Player p = pl(u);
            if (p != null) p.sendMessage("§6[Дуэль] §c" + reason);
        }
        d.aborted = true;
        duels.remove(d.id);
    }

    /** Выгрузить и удалить копию мира (если она уже загружена). */
    private void discardWorld(Duel d) {
        Level lv = d.level;
        if (lv != null) {
            Location lobby = getLobby();
            for (Player p : new ArrayList<>(lv.getPlayers().values())) {
                p.teleport(lobby != null ? lobby : srv().getDefaultLevel().getSafeSpawn());
            }
            srv().unloadLevel(lv, true);
            d.level = null;
        }
        deleteWorldAsync(d.worldName);
    }

    /** Сытость 20/20. Названия методов PlayerFood отличаются в ядрах (setFood / setLevel), поэтому через рефлексию. */
    private static void feed(Player p) {
        Object f = p.getFoodData();
        if (f == null) return;
        for (String n : new String[]{"setFood", "setLevel"}) {
            try {
                f.getClass().getMethod(n, int.class, float.class).invoke(f, 20, 20f);
                return;
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return;
            }
        }
        try {
            f.getClass().getMethod("setFood", int.class).invoke(f, 20);
        } catch (Throwable ignored) {
        }
    }

    private void prepare(Player p, Duel d) {
        if (d.kit != null) plugin.getKits().apply(p, d.kit);
        p.setGamemode(0);
        p.removeAllEffects();
        p.setHealth(p.getMaxHealth());
        feed(p);
        p.setImmobile(true);
    }

    // ===================== боссбар =====================

    private String barText(Duel d) {
        return "§eДуэль начнётся через §f" + Math.max(1, d.countdown) + " §eсек";
    }

    private static String fmt(long sec) {
        return String.format("%02d:%02d", sec / 60, sec % 60);
    }

    /** Показывает/обновляет босс-бар обоим дуэлянтам. */
    private void showBar(Duel d, String text, int pct) {
        pct = Math.max(1, Math.min(100, pct));
        for (UUID u : new UUID[]{d.a, d.b}) {
            Player p = pl(u);
            if (p == null || !p.isOnline()) continue;
            Long id = d.bars.get(u);
            if (id == null) d.bars.put(u, p.createBossBar(text, pct));
            else p.updateBossBar(text, pct, id);
        }
    }

    private boolean lootMode(Duel d) {
        return d.kit == null && cfg().getBoolean("settings.own-gear-loot", true);
    }

    /** Свой лут: проигравший теряет всё снаряжение, оно падает на арене. */
    private void dropLoot(Player loser) {
        try {
            Level lv = loser.getLevel();
            List<Item> all = new ArrayList<>();
            for (Item it : loser.getInventory().getContents().values()) if (!ItemData.isEmpty(it)) all.add(it.clone());
            for (Item it : loser.getInventory().getArmorContents()) if (!ItemData.isEmpty(it)) all.add(it.clone());
            Item off = loser.getOffhandInventory().getItem(0);
            if (!ItemData.isEmpty(off)) all.add(off.clone());
            loser.getInventory().clearAll();
            loser.getInventory().setArmorContents(new Item[]{Item.get(0), Item.get(0), Item.get(0), Item.get(0)});
            loser.getOffhandInventory().setItem(0, Item.get(0));
            loser.getInventory().sendContents(loser);
            loser.getInventory().sendArmorContents(loser);
            for (Item it : all) lv.dropItem(loser, it);
        } catch (Throwable t) {
            plugin.getLogger().warning("Не удалось выбросить лут: " + t);
        }
    }

    private final Map<UUID, cn.nukkit.level.Position> deathSpots = new HashMap<>();

    public void rememberDeath(Player p) {
        deathSpots.put(p.getUniqueId(), p.getPosition().clone());
    }

    /** Где возродить игрока, умершего в дуэли (на арене); одноразово. */
    public cn.nukkit.level.Position deathPosition(Player p) {
        if (!inDuel(p)) {
            deathSpots.remove(p.getUniqueId());
            return null;
        }
        return deathSpots.remove(p.getUniqueId());
    }

    public boolean isLoser(Player p) {
        Duel d = getDuel(p);
        return d != null && d.state == Duel.State.ENDING && d.winner != null && !d.winner.equals(p.getUniqueId());
    }

    private void updateBars(Duel d) {
        String text = barText(d);
        int pct = Math.max(1, Math.min(100, d.total <= 0 ? 100 : d.countdown * 100 / d.total));
        for (Map.Entry<UUID, Long> e : d.bars.entrySet()) {
            Player p = pl(e.getKey());
            if (p != null) p.updateBossBar(text, pct, e.getValue());
        }
    }

    private void removeBars(Duel d) {
        for (Map.Entry<UUID, Long> e : d.bars.entrySet()) {
            Player p = pl(e.getKey());
            if (p != null) p.removeBossBar(e.getValue());
        }
        d.bars.clear();
    }

    // ===================== тик (раз в секунду) =====================

    public void tick() {
        int tpBefore = cfg().getInt("settings.teleport-seconds-before-start", 5);
        int minAfter = Math.max(1, cfg().getInt("settings.min-countdown-after-teleport", 3));
        long timeout = cfg().getInt("settings.prepare-timeout", 60) * 1000L;
        for (Duel d : new ArrayList<>(duels.values())) {
            try {
                tickOne(d, tpBefore, minAfter, timeout);
            } catch (Throwable t) {
                plugin.getLogger().error("Ошибка в дуэли " + d.id + ", она отменена: " + t);
                t.printStackTrace();
                emergency(d);
            }
        }
    }

    /** Аварийная отмена: вернуть игроков, снять заморозку, убрать боссбар и копию мира. */
    private void emergency(Duel d) {
        d.aborted = true;
        try { removeBars(d); } catch (Throwable ignored) { }
        for (UUID u : new UUID[]{d.a, d.b}) {
            Player p = pl(u);
            if (p != null && p.isOnline()) {
                try { p.setImmobile(false); } catch (Throwable ignored) { }
                try {
                    if (d.snapshots.containsKey(u)) restore(p, d);
                } catch (Throwable ignored) { }
                p.sendMessage("§6[Дуэль] §cОшибка при запуске дуэли, она отменена.");
            }
            byPlayer.remove(u);
        }
        duels.remove(d.id);
        try { discardWorld(d); } catch (Throwable t) { deleteWorldAsync(d.worldName); }
    }

    private void tickOne(Duel d, int tpBefore, int minAfter, long timeout) {
        {
            Player a = pl(d.a);
            Player b = pl(d.b);
            switch (d.state) {
                case PREPARING:
                case COUNTDOWN: {
                    if (d.state == Duel.State.PREPARING) {
                        if (System.currentTimeMillis() - d.createdMillis > timeout) {
                            abortPrepare(d, "Карта не загрузилась вовремя.");
                            discardWorld(d);
                            break;
                        }
                        if (d.mapReady && d.countdown <= tpBefore) {
                            if (!teleportPlayers(d)) break;
                            d.state = Duel.State.COUNTDOWN;
                            d.countdown = Math.max(d.countdown, minAfter);
                        }
                    }
                    if (d.countdown > 0) {
                        updateBars(d);
                        d.countdown--;
                    } else if (d.state == Duel.State.COUNTDOWN) {
                        removeBars(d);
                        d.state = Duel.State.ACTIVE;
                        d.startMillis = System.currentTimeMillis();
                        showBar(d, "§7Дуэль: §f00:00", 100);
                        for (Player p : new Player[]{a, b}) {
                            if (p != null) {
                                p.setImmobile(false);
                                p.sendTitle("§aБОЙ!", "", 0, 20, 5);
                            }
                        }
                        getMode(d.modeId).onStart(d);
                        plugin.getServer().getPluginManager().callEvent(new DuelStartEvent(d));
                    } else {
                        updateBars(d);   // карта ещё грузится
                    }
                    break;
                }
                case ACTIVE: {
                    int max = cfg().getInt("settings.max-duel-seconds", 600);
                    long el = (System.currentTimeMillis() - d.startMillis) / 1000L;
                    if (max > 0 && el >= max) {
                        end(d, null, "Время вышло — ничья.");
                    } else {
                        int pct = max > 0 ? (int) ((max - el) * 100 / max) : 100;
                        showBar(d, "§7Дуэль: §f" + fmt(el), pct);
                    }
                    break;
                }
                case ENDING:
                    showBar(d, "§aСбор лута: §f" + fmt(Math.max(0, d.endLeft)) + " §8| §e/duel leave §7— выйти",
                            d.endTotal <= 0 ? 100 : d.endLeft * 100 / d.endTotal);
                    if (--d.endLeft <= 0) finish(d, false);
                    break;
                default:
            }
        }
    }

    // ===================== завершение =====================

    /** Закончить бой. winner = null → ничья. */
    public void end(Duel d, UUID winner, String reason) {
        if (d.state == Duel.State.ENDING) return;
        removeBars(d);
        d.state = Duel.State.ENDING;
        d.winner = winner;
        d.endLeft = Math.max(1, cfg().getInt("settings.loot-seconds", 90));
        d.endTotal = d.endLeft;
        if (winner != null && lootMode(d)) {
            Player loser = pl(d.other(winner));
            if (loser != null) dropLoot(loser);
        }
        getMode(d.modeId).onEnd(d, winner);
        plugin.getServer().getPluginManager().callEvent(new DuelEndEvent(d, winner));
        for (UUID u : new UUID[]{d.a, d.b}) {
            Player p = pl(u);
            if (p == null) continue;
            p.setImmobile(false);
            p.setHealth(p.getMaxHealth());
            if (winner == null) {
                p.sendTitle("§eНичья", "§7" + reason, 0, 50, 10);
            } else if (u.equals(winner)) {
                p.sendTitle("§aПОБЕДА", "§7" + reason, 0, 50, 10);
            } else {
                p.sendTitle("§cПоражение", "§7" + reason, 0, 50, 10);
            }
            p.sendMessage("§6[Дуэль] §7" + (winner == null ? "Ничья." : "Победитель: §a" + (winner.equals(d.a) ? d.nameA : d.nameB)));
        }
    }

    /** Игрок вышел/сдался. */
    public void forfeit(Player p, boolean quitting) {
        leaveQueue(p);
        requests.remove(p.getUniqueId());
        removeRequestsFrom(p.getUniqueId());
        plugin.getMenus().forget(p);
        Duel d = getDuel(p);
        if (d == null) return;
        if (d.state == Duel.State.PREPARING) {
            d.aborted = true;
            removeBars(d);
            UUID o = d.other(p.getUniqueId());
            byPlayer.remove(p.getUniqueId());
            byPlayer.remove(o);
            duels.remove(d.id);
            Player op = pl(o);
            if (op != null) op.sendMessage("§6[Дуэль] §cСоперник вышел, дуэль отменена.");
            if (d.mapReady) discardWorld(d);   // если карта ещё копируется — уберёт onCopied
            return;
        }
        if (d.state != Duel.State.ENDING) {
            end(d, d.other(p.getUniqueId()), p.getName() + " сдался");
        }
        if (quitting) restore(p, d);
        else leaveEnded(p, d);
    }

    /** /duel leave после боя (или сдача): игрок выходит сразу, второй остаётся собирать лут. */
    private void leaveEnded(Player p, Duel d) {
        if (d.snapshots.containsKey(p.getUniqueId())) restore(p, d);
        else byPlayer.remove(p.getUniqueId());
        Long id = d.bars.remove(p.getUniqueId());
        if (id != null) p.removeBossBar(id);
        if (!byPlayer.containsKey(d.a) && !byPlayer.containsKey(d.b)) finish(d, false);
    }

    private void restore(Player p, Duel d) {
        Snapshot s = d.snapshots.remove(p.getUniqueId());
        byPlayer.remove(p.getUniqueId());
        p.setImmobile(false);
        p.removeAllEffects();
        p.setHealth(p.getMaxHealth());
        feed(p);
        boolean restoreInv = d.kit != null
                || (!(lootMode(d) && d.winner != null) && cfg().getBoolean("settings.restore-own-gear", true));
        if (s != null) {
            if (restoreInv) s.restoreInventory(p);
            p.setGamemode(s.gamemode);
        }
        Location lobby = getLobby();
        if (lobby != null) p.teleport(lobby);
        else if (s != null && s.location != null && s.location.getLevel() != null) p.teleport(s.location);
        else p.teleport(srv().getDefaultLevel().getSafeSpawn());
    }

    /** Возврат игроков, выгрузка и удаление копии мира. */
    private void finish(Duel d, boolean sync) {
        for (UUID u : new UUID[]{d.a, d.b}) {
            Player p = pl(u);
            if (p != null && d.snapshots.containsKey(u)) restore(p, d);
            else byPlayer.remove(u);
        }
        duels.remove(d.id);
        Level lv = d.level;
        if (lv != null) {
            Location lobby = getLobby();
            for (Player p : new ArrayList<>(lv.getPlayers().values())) {
                p.teleport(lobby != null ? lobby : srv().getDefaultLevel().getSafeSpawn());
            }
            srv().unloadLevel(lv, true);
        }
        if (sync) WorldCopier.delete(new File(worldsDir(), d.worldName));
        else deleteWorldAsync(d.worldName);
    }

    private void deleteWorldAsync(final String world) {
        Thread th = new Thread(() -> WorldCopier.delete(new File(worldsDir(), world)), "Deul-WorldDelete");
        th.setDaemon(true);
        th.start();
    }

    /** Удаляет копии, оставшиеся после краша/остановки. */
    public void cleanupLeftovers() {
        File[] list = worldsDir().listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory() && f.getName().startsWith("duel_")) {
                WorldCopier.delete(f);
                plugin.getLogger().info("Удалена остаточная копия арены: " + f.getName());
            }
        }
    }

    public void shutdown() {
        for (Duel d : new ArrayList<>(duels.values())) {
            d.aborted = true;
            removeBars(d);
            d.snapshots.keySet().forEach(u -> {
                Player p = pl(u);
                if (p != null) restore(p, d);
            });
            if (d.level != null) {
                Location lobby = getLobby();
                for (Player p : new ArrayList<>(d.level.getPlayers().values())) {
                    p.teleport(lobby != null ? lobby : srv().getDefaultLevel().getSafeSpawn());
                }
                srv().unloadLevel(d.level, true);
            }
            WorldCopier.delete(new File(worldsDir(), d.worldName));
        }
        duels.clear();
        byPlayer.clear();
    }
}
