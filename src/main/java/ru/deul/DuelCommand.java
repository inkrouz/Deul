package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.command.CommandSender;

import java.io.File;
import java.util.ArrayList;

public class DuelCommand {

    private final DeulPlugin plugin;

    public DuelCommand(DeulPlugin plugin) {
        this.plugin = plugin;
    }

    private void ok(CommandSender s, String t) { s.sendMessage("§a" + t); }

    private void err(CommandSender s, String t) { s.sendMessage("§c" + t); }

    private static boolean isAdmin(CommandSender s) {
        return s.isOp() || s.hasPermission("duel.admin");
    }

    private boolean admin(CommandSender s) {
        if (isAdmin(s)) return true;
        err(s, "Нет прав.");
        return false;
    }

    private void help(CommandSender s) {
        s.sendMessage("§6=== Deul ===");
        String[] h = {
                "/duel <игрок> — вызвать на дуэль (каждый со своей экипировкой)",
                "/duel kit — меню китов: очередь, вызовы, принять / отказать",
                "/duel accept [ник] | deny [ник] — принять / отклонить вызов",
                "/duel queue [кит|own] — поиск дуэли; /duel leave — выйти из очереди / сдаться / выйти после боя",
        };
        for (String x : h) s.sendMessage("§e" + x);
        if (isAdmin(s)) {
            String[] a = {
                    "/duel setlobby — лобби (возврат после дуэли)",
                    "/duel arena create <имя> [папка_мира] | delete <имя> | list | toggle <имя>",
                    "/duel arena setspawn1 <имя> | setspawn2 <имя> — точки спавна",
                    "/duel kit save <имя> (из твоего инвентаря) | delete <имя> | list — управление китами",
                    "/duel stopall — завершить все дуэли, /duel reload",
            };
            for (String x : a) s.sendMessage("§b" + x);
        }
    }

    public boolean handle(CommandSender s, String[] a) {
        if (a.length == 0) {
            help(s);
            return true;
        }
        String sub = a[0].toLowerCase();
        DuelManager dm = plugin.getDuels();
        switch (sub) {
            case "help":
                help(s);
                return true;
            case "challenge":
            case "vs":
                if (a.length < 2) { err(s, "/duel <игрок> [арена|random] [кит|own]"); return true; }
                return challenge(s, a[1], a.length > 2 ? a[2] : null, a.length > 3 ? a[3] : null);
            case "accept": {
                if (!(s instanceof Player)) return true;
                Player me = (Player) s;
                String e;
                if (a.length > 1) {
                    Player f = plugin.getServer().getPlayer(a[1]);
                    e = f == null ? "Игрок не найден." : dm.acceptFrom(me, f.getUniqueId());
                } else {
                    e = dm.accept(me);
                }
                if (e != null) err(s, e);
                return true;
            }
            case "deny": {
                if (s instanceof Player) {
                    if (a.length > 1) {
                        Player f = plugin.getServer().getPlayer(a[1]);
                        if (f != null) dm.denyFrom((Player) s, f.getUniqueId());
                    } else {
                        dm.deny((Player) s);
                    }
                }
                return true;
            }
            case "queue": {
                if (!(s instanceof Player)) return true;
                String kit = a.length > 1 && !a[1].equalsIgnoreCase("own") ? a[1] : null;
                String e = dm.joinQueue((Player) s, kit, null);
                if (e != null) err(s, e);
                return true;
            }
            case "leave": {
                if (!(s instanceof Player)) return true;
                Player p = (Player) s;
                if (dm.inDuel(p)) dm.forfeit(p, false);
                else if (dm.leaveQueue(p)) ok(s, "Ты вышел из очереди.");
                else err(s, "Ты не в дуэли и не в очереди.");
                return true;
            }
            case "setlobby": {
                if (!admin(s)) return true;
                if (!(s instanceof Player)) return true;
                dm.setLobby((Player) s);
                ok(s, "Лобби установлено.");
                return true;
            }
            case "arena":
                return arena(s, a);
            case "kit":
                return kit(s, a);
            case "stopall": {
                if (!admin(s)) return true;
                int n = dm.getDuels().size();
                for (Duel d : new ArrayList<>(dm.getDuels())) {
                    if (d.state == Duel.State.ACTIVE || d.state == Duel.State.COUNTDOWN) dm.end(d, null, "Остановлено админом");
                }
                ok(s, "Завершено дуэлей: " + n);
                return true;
            }
            case "reload": {
                if (!admin(s)) return true;
                plugin.reloadConfig();
                plugin.getArenas().load();
                plugin.getKits().load();
                ok(s, "Перезагружено.");
                return true;
            }
            default: {
                // /duel <игрок> [арена|random] [кит|own]
                if (s instanceof Player && plugin.getServer().getPlayer(a[0]) != null) {
                    return challenge(s, a[0], a.length > 1 ? a[1] : null, a.length > 2 ? a[2] : null);
                }
                help(s);
                return true;
            }
        }
    }

    private boolean challenge(CommandSender s, String target, String arenaArg, String kitArg) {
        if (!(s instanceof Player)) { err(s, "Только для игрока."); return true; }
        Player t = plugin.getServer().getPlayer(target);
        if (t == null) { err(s, "Игрок не найден."); return true; }
        String arena = arenaArg != null && !arenaArg.equalsIgnoreCase("random") ? arenaArg : null;
        String kit = kitArg != null && !kitArg.equalsIgnoreCase("own") ? kitArg : null;
        String e = plugin.getDuels().sendRequest((Player) s, t, arena, kit, null);
        if (e != null) err(s, e); else ok(s, "Вызов отправлен игроку " + t.getName() + ".");
        return true;
    }

    private boolean arena(CommandSender s, String[] a) {
        if (!admin(s)) return true;
        ArenaManager am = plugin.getArenas();
        if (a.length < 2) { help(s); return true; }
        String sub = a[1].toLowerCase();
        switch (sub) {
            case "list": {
                if (am.all().isEmpty()) { s.sendMessage("Арен нет."); return true; }
                for (Arena x : am.all()) {
                    s.sendMessage("§e" + x.name + " §7мир: " + x.template + " | " + (x.enabled ? "вкл" : "выкл")
                            + " | спавны: " + (x.s1 != null ? "1" : "-") + (x.s2 != null ? "2" : "-"));
                }
                return true;
            }
            case "create": {
                if (a.length < 3) { err(s, "/duel arena create <имя> [папка_мира]"); return true; }
                if (!a[2].matches("[A-Za-z0-9_-]+")) { err(s, "Имя: латиница, цифры, _ и -"); return true; }
                if (am.get(a[2]) != null) { err(s, "Такая арена уже есть."); return true; }
                String world = a.length > 3 ? a[3] : (s instanceof Player ? ((Player) s).getLevel().getFolderName() : null);
                if (world == null) { err(s, "Укажи папку мира."); return true; }
                File dir = new File(plugin.getServer().getDataPath(), "worlds/" + world);
                if (!dir.isDirectory()) { err(s, "Папка мира не найдена: " + world); return true; }
                am.create(a[2], world);
                ok(s, "Арена создана (шаблон: " + world + "). Теперь /duel arena setspawn1 и setspawn2 " + a[2]);
                return true;
            }
            case "delete": {
                if (a.length < 3) { err(s, "/duel arena delete <имя>"); return true; }
                if (am.delete(a[2])) ok(s, "Арена удалена (мир-шаблон не тронут)."); else err(s, "Арена не найдена.");
                return true;
            }
            case "toggle": {
                Arena x = a.length > 2 ? am.get(a[2]) : null;
                if (x == null) { err(s, "Арена не найдена."); return true; }
                x.enabled = !x.enabled;
                am.save();
                ok(s, x.name + ": " + (x.enabled ? "включена" : "выключена"));
                return true;
            }
            case "setspawn1":
            case "setspawn2": {
                if (!(s instanceof Player)) return true;
                Arena x = a.length > 2 ? am.get(a[2]) : null;
                if (x == null) { err(s, "Арена не найдена."); return true; }
                Player p = (Player) s;
                if (!p.getLevel().getFolderName().equals(x.template)) {
                    err(s, "Встань в мир-шаблон арены: " + x.template);
                    return true;
                }
                Spawn sp = new Spawn(p.getX(), p.getY(), p.getZ(), p.getYaw(), p.getPitch());
                if (sub.equals("setspawn1")) x.s1 = sp; else x.s2 = sp;
                am.save();
                ok(s, "Точка установлена. Готова: " + x.ready());
                return true;
            }
            default:
                help(s);
                return true;
        }
    }

    /** Имя из аргументов с индекса from (с пробелами). */
    private static String joinName(String[] a, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < a.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(a[i]);
        }
        return sb.toString().trim();
    }

    private boolean kit(CommandSender s, String[] a) {
        // /duel kit — меню для всех игроков
        if (a.length < 2) {
            if (!(s instanceof Player)) { err(s, "Только для игрока."); return true; }
            plugin.getMenus().openKits((Player) s);
            return true;
        }
        if (!admin(s)) return true;
        KitManager km = plugin.getKits();
        switch (a[1].toLowerCase()) {
            case "list": {
                if (km.all().isEmpty()) { s.sendMessage("Китов нет."); return true; }
                for (Kit k : km.all()) s.sendMessage("§e" + k.name + " §7предметов: " + k.items.size());
                return true;
            }
            case "save": {
                if (!(s instanceof Player)) return true;
                String name = joinName(a, 2);
                if (name.isEmpty()) { err(s, "/duel kit save <имя> (можно по-русски и с пробелами)"); return true; }
                if (!name.matches("[\\p{L}\\p{N}_ -]{1,24}")) { err(s, "Имя: буквы (в т.ч. русские), цифры, пробел, _ и - (до 24 символов)"); return true; }
                Kit k = km.saveFrom(name, (Player) s);
                ok(s, "Кит " + k.name + " сохранён (предметов: " + k.items.size() + ", с броней и левой рукой).");
                return true;
            }
            case "delete": {
                String name = joinName(a, 2);
                if (name.isEmpty()) { err(s, "/duel kit delete <имя>"); return true; }
                if (km.delete(name)) ok(s, "Кит удалён."); else err(s, "Кит не найден.");
                return true;
            }
            default:
                help(s);
                return true;
        }
    }
}
