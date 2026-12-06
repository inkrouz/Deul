package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.item.Item;
import ru.deul.gui.FakeInventory;

import java.util.*;

/**
 * Меню /duel kit (фейковые сундуки под землёй, видит и слышит только открывший):
 * 1) выбор кита; 2) очередь кита: сверху те, кто в очереди (клик = вызов), красная полоса,
 * снизу те, кто вызвал тебя (клик = окно принять/отказать); 3) одинарный сундук принять/отказать.
 */
public class DuelMenus {

    private enum Type { KITS, QUEUE, CONFIRM }

    private static class State {
        Type type;
        String kit;
        UUID from;
        FakeInventory inv;
        String sig = "";
    }

    private static final int[] KIT_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private static final int[] INCOMING_SLOTS = {36, 37, 38, 39, 40, 41, 42, 43, 44, 46, 47, 48, 49, 50, 51, 52};

    private final DeulPlugin plugin;
    private final Map<UUID, State> open = new HashMap<>();

    public DuelMenus(DeulPlugin plugin) {
        this.plugin = plugin;
    }

    // ===================== предметы =====================

    /** Предмет по современному названию (на ядре Ruppim старые числовые id не всегда рисуются), запасной вариант — числовой id. */
    private static Item base(int id, int meta) {
        String n;
        switch (id * 100 + meta) {
            case 16007: n = "gray_stained_glass_pane"; break;
            case 16014: n = "red_stained_glass_pane"; break;
            case 24114: n = "red_stained_glass"; break;
            case 24105: n = "lime_stained_glass"; break;
            case 16600: n = "barrier"; break;
            case 26700: n = "iron_sword"; break;
            case 26200: n = "arrow"; break;
            case 39703: n = "player_head"; break;
            default: n = null;
        }
        Item it = null;
        if (n != null) {
            try {
                it = Item.fromString("minecraft:" + n);
            } catch (Throwable ignored) {
            }
        }
        if (it == null || it.isNull()) it = Item.get(id, meta, 1);
        it = it.clone();
        it.setCount(1);
        return it;
    }

    private static Item item(int id, int meta, String name, String... lore) {
        Item it = base(id, meta);
        it.setCustomName("§r" + name);
        if (lore.length > 0) it.setLore(lore);
        return it;
    }

    private static Item pane(int meta) {
        return item(160, meta, " ");
    }

    private static Item glass(int meta, String name, String... lore) {
        return item(241, meta, name, lore);
    }

    private static Item head(String nick, String... lore) {
        return item(397, 3, "§e" + nick, lore);
    }

    private DuelManager dm() { return plugin.getDuels(); }

    private String title(String key, String def) {
        return DuelManager.c(plugin.getConfig().getString("menu." + key, def));
    }

    private State track(Player p, Type type, String kit, UUID from, FakeInventory inv) {
        State st = new State();
        st.type = type;
        st.kit = kit;
        st.from = from;
        st.inv = inv;
        open.put(p.getUniqueId(), st);
        inv.setCloseHook(pl -> {
            State cur = open.get(pl.getUniqueId());
            if (cur != null && cur.inv == inv) open.remove(pl.getUniqueId());
        });
        return st;
    }

    // ===================== выбор кита =====================

    public void openKits(Player p) {
        if (dm().inDuel(p)) {
            p.sendMessage("§6[Дуэль] §cТы уже в дуэли.");
            return;
        }
        FakeInventory inv = new FakeInventory(title("kits-title", "§8Дуэли: выбери кит"), true, true);
        State st = track(p, Type.KITS, null, null, inv);
        fillKits(p, st);
        st.sig = signature(p, st);
        inv.openFor(p);
    }

    private void fillKits(Player p, State st) {
        FakeInventory inv = st.inv;
        inv.reset();
        for (int i = 0; i < 54; i++) inv.setItem(i, pane(7), false);
        List<Kit> kits = new ArrayList<>(plugin.getKits().all());
        if (kits.isEmpty()) {
            inv.setItem(22, item(166, 0, "§cКитов пока нет", "§7Админ добавит: /duel kit save <имя>"), false);
            return;
        }
        for (int i = 0; i < kits.size() && i < KIT_SLOTS.length; i++) {
            final Kit k = kits.get(i);
            int n = dm().queueCount(k.name, p);
            Item icon = item(267, 0, "§e" + k.name,
                    " ",
                    "§7В очереди: §f" + n,
                    " ",
                    "§aНажми §7— встать в очередь на этот кит");
            inv.setButton(KIT_SLOTS[i], icon, who -> {
                String e = dm().joinKitQueue(who, k.name);
                if (e != null) {
                    who.sendMessage("§6[Дуэль] §c" + e);
                    return;
                }
                openQueue(who, k.name);
            });
        }
    }

    // ===================== очередь кита =====================

    public void openQueue(Player p, String kitName) {
        FakeInventory inv = new FakeInventory(title("queue-title", "§8Очередь: ") + kitName, true, true);
        State st = track(p, Type.QUEUE, kitName, null, inv);
        fillQueue(p, st);
        st.sig = signature(p, st);
        inv.openFor(p);
    }

    private void fillQueue(Player p, State st) {
        FakeInventory inv = st.inv;
        final String kitName = st.kit;
        inv.reset();
        // красная полоса по середине
        for (int i = 27; i < 36; i++) inv.setItem(i, pane(14), false);

        // сверху: кто в очереди на этот кит
        List<Player> queued = dm().kitQueue(kitName, p);
        for (int i = 0; i < queued.size() && i < 27; i++) {
            final Player t = queued.get(i);
            inv.setButton(i, head(t.getName(), " ", "§7Кит: §f" + kitName, " ", "§aНажми §7— вызвать на дуэль"), who -> {
                String e = dm().sendRequest(who, t, null, kitName, null);
                if (e != null) who.sendMessage("§6[Дуэль] §c" + e);
                else who.sendMessage("§6[Дуэль] §7Вызов отправлен игроку §e" + t.getName() + "§7.");
            });
        }

        // снизу: кто вызвал меня
        List<DuelManager.Request> in = dm().getRequests(p);
        for (int i = 0; i < in.size() && i < INCOMING_SLOTS.length; i++) {
            final DuelManager.Request r = in.get(i);
            inv.setButton(INCOMING_SLOTS[i], head(r.fromName, " ", "§7Вызывает тебя на дуэль",
                    "§7Кит: §f" + (r.kit == null ? "своя экипировка" : r.kit), " ", "§aНажми §7— ответить"),
                    who -> openConfirm(who, r.from));
        }

        inv.setButton(45, item(262, 0, "§7Назад", "§7К списку китов"), who -> openKits(who));
        inv.setButton(53, item(166, 0, "§cВыйти из очереди"), who -> {
            dm().leaveQueue(who);
            who.sendMessage("§6[Дуэль] §7Ты вышел из очереди.");
            openKits(who);
        });
    }

    // ===================== принять / отказать =====================

    public void openConfirm(Player p, UUID from) {
        DuelManager.Request r = dm().getRequestFrom(p, from);
        if (r == null) {
            p.sendMessage("§6[Дуэль] §7Вызов уже недействителен.");
            State cur = open.get(p.getUniqueId());
            if (cur != null && cur.kit != null) openQueue(p, cur.kit); else openKits(p);
            return;
        }
        State prev = open.get(p.getUniqueId());
        final String backKit = prev != null ? prev.kit : null;
        FakeInventory inv = new FakeInventory(title("confirm-title", "§8Вызов на дуэль"), true, false);
        State st = track(p, Type.CONFIRM, backKit, from, inv);
        fillConfirm(p, st);
        inv.openFor(p);
    }

    private void fillConfirm(Player p, State st) {
        FakeInventory inv = st.inv;
        final UUID from = st.from;
        final String backKit = st.kit;
        DuelManager.Request r = dm().getRequestFrom(p, from);
        inv.reset();
        for (int i = 0; i < 27; i++) inv.setItem(i, pane(7), false);
        String nick = r == null ? "?" : r.fromName;
        String kit = r == null || r.kit == null ? "своя экипировка" : r.kit;
        inv.setItem(13, head(nick, " ", "§7Вызывает тебя на дуэль", "§7Кит: §f" + kit), false);
        inv.setButton(11, glass(14, "§c§lОтказать"), who -> {
            dm().denyFrom(who, from);
            back(who, backKit);
        });
        inv.setButton(15, glass(5, "§a§lПринять"), who -> {
            FakeInventory.closeFor(who);
            String e = dm().acceptFrom(who, from);
            if (e != null) who.sendMessage("§6[Дуэль] §c" + e);
        });
    }

    private void back(Player p, String kit) {
        if (kit != null) openQueue(p, kit); else openKits(p);
    }

    // ===================== обновление открытых меню (раз в секунду) =====================

    public void refresh() {
        for (Map.Entry<UUID, State> e : new ArrayList<>(open.entrySet())) {
            Player p = null;
            for (Player x : plugin.getServer().getOnlinePlayers().values()) {
                if (x.getUniqueId().equals(e.getKey())) { p = x; break; }
            }
            State st = e.getValue();
            if (p == null || !p.isOnline()) {
                open.remove(e.getKey());
                continue;
            }
            if (!st.inv.isOpenBy(p)) continue;
            try {
                String sig = signature(p, st);
                if (sig.equals(st.sig)) continue;   // ничего не изменилось — не трогаем окно (без мерцания)
                st.sig = sig;
                switch (st.type) {
                    case KITS: fillKits(p, st); break;
                    case QUEUE: fillQueue(p, st); break;
                    case CONFIRM:
                        if (dm().getRequestFrom(p, st.from) == null) {
                            p.sendMessage("§6[Дуэль] §7Вызов больше недействителен.");
                            back(p, st.kit);
                            continue;
                        }
                        break;
                    default:
                }
                st.inv.sendContents(p);
            } catch (Throwable t) {
                plugin.getLogger().warning("Обновление меню дуэлей: " + t);
            }
        }
    }

    private String signature(Player p, State st) {
        StringBuilder sb = new StringBuilder();
        switch (st.type) {
            case KITS:
                for (Kit k : plugin.getKits().all()) sb.append(k.name).append(':').append(dm().queueCount(k.name, p)).append(';');
                break;
            case QUEUE:
                for (Player q : dm().kitQueue(st.kit, p)) sb.append(q.getName()).append(',');
                sb.append('|');
                for (DuelManager.Request r : dm().getRequests(p)) sb.append(r.fromName).append(':').append(r.kit).append(',');
                break;
            default:
                sb.append(dm().getRequestFrom(p, st.from) != null);
        }
        return sb.toString();
    }

    public void forget(Player p) {
        open.remove(p.getUniqueId());
    }
}
