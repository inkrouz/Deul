package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.level.Level;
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
    private final Map<UUID, Request> requests = new HashMap<>();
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
        Request r = new Request();
        r.from = from.getUniqueId();
        r.fromName = from.getName();
        r.arena = arena;
        r.kit = kit;
        r.mode = mode;
        r.expires = System.currentTimeMillis() + cfg().getInt("settings.request-timeout", 30) * 1000L;
        requests.put(to.getUniqueId(), r);
        to.sendMessage("§6[Дуэль] §e" + from.getName() + " §7вызывает тебя на дуэль. Экипировка: §f"
                + (kit == null ? "своя" : kit) + "§7. §a/duel accept §7или §c/duel deny");
        plugin.getGui().showIncoming(to, r);
        return null;
    }

    public Request getRequest(Player to) {
        Request r = requests.get(to.getUniqueId());
        if (r != null && r.expires < System.currentTimeMillis()) {
            requests.remove(to.getUniqueId());
            return null;
        }
        return r;
    }

    public String accept(Player to) {
        Request r = getRequest(to);
        if (r == null) return "Нет активных вызовов.";
        requests.remove(to.getUniqueId());
        Player from = srv().getPlayer(r.fromName);
        if (from == null || !from.isOnline()) return "Игрок вышел.";
        Arena arena = r.arena == null ? null : plugin.getArenas().get(r.arena);
        Kit kit = r.kit == null ? null : plugin.getKits().get(r.kit);
        return start(from, to, arena, kit, r.mode);
    }

    public void deny(Player to) {
        Request r = requests.remove(to.getUniqueId());
        if (r == null) return;
        Player from = srv().getPlayer(r.fromName);
        if (from != null) from.sendMessage("§6[Дуэль] §c" + to.getName() + " отклонил вызов.");
        to.sendMessage("§6[Дуэль] §7Вызов отклонён.");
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
        return queue.remove(p.getUniqueId()) != null;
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
        duels.put(d.id, d);
        byPlayer.put(a.getUniqueId(), d);
        byPlayer.put(b.getUniqueId(), d);
        queue.remove(a.getUniqueId());
        queue.remove(b.getUniqueId());
        requests.remove(a.getUniqueId());
        requests.remove(b.getUniqueId());

        String msg = "§6[Дуэль] §7Создаю копию арены §f" + arena.name + "§7...";
        a.sendMessage(msg);
        b.sendMessage(msg);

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
        d.snapshots.put(d.a, Snapshot.take(a));
        d.snapshots.put(d.b, Snapshot.take(b));
        prepare(a, d);
        prepare(b, d);
        a.teleport(d.arena.s1.at(d.level));
        b.teleport(d.arena.s2.at(d.level));
        d.state = Duel.State.COUNTDOWN;
        d.countdown = Math.max(1, cfg().getInt("settings.countdown", 5));
        String info = "§6[Дуэль] §e" + d.nameA + " §7vs §e" + d.nameB + " §8| §7Карта: §f" + d.arena.name
                + " §8| §7Экипировка: §f" + d.loadoutName();
        a.sendMessage(info);
        b.sendMessage(info);
    }

    private void abortPrepare(Duel d, String reason) {
        for (UUID u : new UUID[]{d.a, d.b}) {
            byPlayer.remove(u);
            Player p = pl(u);
            if (p != null) p.sendMessage("§6[Дуэль] §c" + reason);
        }
        d.aborted = true;
        duels.remove(d.id);
    }

    private void prepare(Player p, Duel d) {
        if (d.kit != null) plugin.getKits().apply(p, d.kit);
        p.setGamemode(0);
        p.removeAllEffects();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setLevel(20, 20f);
        p.setImmobile(true);
    }

    // ===================== тик (раз в секунду) =====================

    public void tick() {
        for (Duel d : new ArrayList<>(duels.values())) {
            Player a = pl(d.a);
            Player b = pl(d.b);
            switch (d.state) {
                case COUNTDOWN:
                    if (d.countdown > 0) {
                        for (Player p : new Player[]{a, b}) {
                            if (p != null) p.sendTitle("§e" + d.countdown, "§7приготовься", 0, 25, 0);
                        }
                        d.countdown--;
                    } else {
                        d.state = Duel.State.ACTIVE;
                        d.startMillis = System.currentTimeMillis();
                        for (Player p : new Player[]{a, b}) {
                            if (p != null) {
                                p.setImmobile(false);
                                p.sendTitle("§aБОЙ!", "", 0, 20, 5);
                            }
                        }
                        getMode(d.modeId).onStart(d);
                        plugin.getServer().getPluginManager().callEvent(new DuelStartEvent(d));
                    }
                    break;
                case ACTIVE:
                    int max = cfg().getInt("settings.max-duel-seconds", 600);
                    long el = (System.currentTimeMillis() - d.startMillis) / 1000L;
                    if (max > 0 && el >= max) {
                        end(d, null, "Время вышло — ничья.");
                    } else {
                        String t = String.format("%02d:%02d", el / 60, el % 60);
                        for (Player p : new Player[]{a, b}) if (p != null) p.sendPopup("§7" + t);
                    }
                    break;
                case ENDING:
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
        d.state = Duel.State.ENDING;
        d.winner = winner;
        d.endLeft = Math.max(1, cfg().getInt("settings.end-delay", 3));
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
        Duel d = getDuel(p);
        if (d == null) return;
        if (d.state == Duel.State.PREPARING) {
            d.aborted = true;
            UUID o = d.other(p.getUniqueId());
            byPlayer.remove(p.getUniqueId());
            byPlayer.remove(o);
            duels.remove(d.id);
            Player op = pl(o);
            if (op != null) op.sendMessage("§6[Дуэль] §cСоперник вышел, дуэль отменена.");
            return;
        }
        if (d.state != Duel.State.ENDING) {
            end(d, d.other(p.getUniqueId()), p.getName() + " сдался");
        }
        if (quitting) restore(p, d);
    }

    private void restore(Player p, Duel d) {
        Snapshot s = d.snapshots.remove(p.getUniqueId());
        byPlayer.remove(p.getUniqueId());
        p.setImmobile(false);
        p.removeAllEffects();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setLevel(20, 20f);
        boolean restoreInv = d.kit != null || cfg().getBoolean("settings.restore-own-gear", true);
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
