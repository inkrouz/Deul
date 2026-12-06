package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.element.ElementDropdown;
import cn.nukkit.form.element.ElementLabel;
import cn.nukkit.form.response.FormResponseCustom;
import cn.nukkit.form.response.FormResponseSimple;
import cn.nukkit.form.window.FormWindow;
import cn.nukkit.form.window.FormWindowCustom;
import cn.nukkit.form.window.FormWindowSimple;

import java.util.*;
import java.util.function.Consumer;

public class DuelGui implements Listener {

    private final DeulPlugin plugin;
    private final Map<UUID, Map<Integer, Consumer<Object>>> handlers = new HashMap<>();

    public DuelGui(DeulPlugin plugin) {
        this.plugin = plugin;
    }

    private void show(Player p, FormWindow w, Consumer<Object> h) {
        int id = p.showFormWindow(w);
        handlers.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(id, h);
    }

    @EventHandler
    public void onForm(PlayerFormRespondedEvent e) {
        Map<Integer, Consumer<Object>> map = handlers.get(e.getPlayer().getUniqueId());
        if (map == null) return;
        Consumer<Object> h = map.remove(e.getFormID());
        if (h == null || e.wasClosed() || e.getResponse() == null) return;
        try {
            h.accept(e.getResponse());
        } catch (Exception ex) {
            e.getPlayer().sendMessage("§cОшибка GUI: " + ex.getMessage());
        }
    }

    private void result(Player p, String err) {
        if (err != null) p.sendMessage("§6[Дуэль] §c" + err);
    }

    // ===================== главное меню =====================

    public void openMain(Player p) {
        DuelManager dm = plugin.getDuels();
        FormWindowSimple f = new FormWindowSimple("§l§6Дуэли",
                "Бой проходит в отдельной копии карты, после дуэли она удаляется.");
        final boolean inDuel = dm.inDuel(p);
        final boolean queued = dm.inQueue(p);
        if (inDuel) {
            f.addButton(new ElementButton("§cСдаться"));
        } else {
            f.addButton(new ElementButton("Вызвать игрока"));
            f.addButton(new ElementButton(queued ? "§cВыйти из очереди" : "Поиск дуэли (очередь)"));
        }
        show(p, f, r -> {
            int id = ((FormResponseSimple) r).getClickedButtonId();
            if (inDuel) {
                dm.forfeit(p, false);
            } else if (id == 0) {
                openChallenge(p);
            } else if (queued) {
                dm.leaveQueue(p);
                p.sendMessage("§6[Дуэль] §7Ты вышел из очереди.");
            } else {
                openQueue(p);
            }
        });
    }

    private List<String> loadouts() {
        List<String> l = new ArrayList<>();
        l.add("Своя экипировка");
        for (Kit k : plugin.getKits().all()) l.add("Кит: " + k.name);
        return l;
    }

    private String kitOf(int idx) {
        if (idx <= 0) return null;
        List<Kit> ks = new ArrayList<>(plugin.getKits().all());
        return idx - 1 < ks.size() ? ks.get(idx - 1).name : null;
    }

    private List<String> modeNames() {
        List<String> l = new ArrayList<>();
        for (DuelMode m : plugin.getDuels().getModes()) l.add(m.getDisplayName());
        return l;
    }

    private String modeOf(int idx) {
        List<DuelMode> ms = new ArrayList<>(plugin.getDuels().getModes());
        return idx >= 0 && idx < ms.size() ? ms.get(idx).getId() : null;
    }

    // ===================== вызов игрока =====================

    private void openChallenge(Player p) {
        List<Player> online = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Player o : plugin.getServer().getOnlinePlayers().values()) {
            if (o != p && !plugin.getDuels().inDuel(o)) {
                online.add(o);
                names.add(o.getName());
            }
        }
        if (online.isEmpty()) {
            p.sendMessage("§6[Дуэль] §cНет свободных игроков онлайн.");
            return;
        }
        List<String> arenaNames = new ArrayList<>();
        arenaNames.add("Случайная");
        List<Arena> ready = plugin.getArenas().ready();
        for (Arena a : ready) arenaNames.add(a.name);
        List<String> modes = modeNames();
        final boolean multiMode = modes.size() > 1;

        FormWindowCustom f = new FormWindowCustom("Вызов на дуэль");
        f.addElement(new ElementDropdown("Соперник", names, 0));          // 0
        f.addElement(new ElementDropdown("Карта", arenaNames, 0));        // 1
        f.addElement(new ElementDropdown("Экипировка", loadouts(), 0));   // 2
        if (multiMode) f.addElement(new ElementDropdown("Режим", modes, 0)); // 3
        show(p, f, r -> {
            FormResponseCustom c = (FormResponseCustom) r;
            Player target = online.get(c.getDropdownResponse(0).getElementID());
            int ai = c.getDropdownResponse(1).getElementID();
            String arena = ai <= 0 ? null : ready.get(ai - 1).name;
            String kit = kitOf(c.getDropdownResponse(2).getElementID());
            String mode = multiMode ? modeOf(c.getDropdownResponse(3).getElementID()) : null;
            String err = plugin.getDuels().sendRequest(p, target, arena, kit, mode);
            if (err != null) result(p, err);
            else p.sendMessage("§6[Дуэль] §7Вызов отправлен игроку §e" + target.getName());
        });
    }

    // ===================== очередь =====================

    private void openQueue(Player p) {
        List<String> modes = modeNames();
        final boolean multiMode = modes.size() > 1;
        FormWindowCustom f = new FormWindowCustom("Поиск дуэли");
        f.addElement(new ElementLabel("Матч подбирается с игроком, выбравшим то же."));
        f.addElement(new ElementDropdown("Экипировка", loadouts(), 0));   // 1
        if (multiMode) f.addElement(new ElementDropdown("Режим", modes, 0)); // 2
        show(p, f, r -> {
            FormResponseCustom c = (FormResponseCustom) r;
            String kit = kitOf(c.getDropdownResponse(1).getElementID());
            String mode = multiMode ? modeOf(c.getDropdownResponse(2).getElementID()) : null;
            result(p, plugin.getDuels().joinQueue(p, kit, mode));
        });
    }

    // ===================== входящий вызов =====================

    public void showIncoming(Player to, DuelManager.Request req) {
        FormWindowSimple f = new FormWindowSimple("Вызов на дуэль",
                req.fromName + " вызывает тебя на дуэль\nКарта: " + (req.arena == null ? "случайная" : req.arena)
                        + "\nЭкипировка: " + (req.kit == null ? "своя" : req.kit));
        f.addButton(new ElementButton("§aПринять"));
        f.addButton(new ElementButton("§cОтклонить"));
        show(to, f, r -> {
            if (((FormResponseSimple) r).getClickedButtonId() == 0) result(to, plugin.getDuels().accept(to));
            else plugin.getDuels().deny(to);
        });
    }
}
