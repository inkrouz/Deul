package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.player.PlayerCommandPreprocessEvent;
import cn.nukkit.event.player.PlayerQuitEvent;

import java.util.List;

public class DuelListener implements Listener {

    private final DeulPlugin plugin;

    public DuelListener(DeulPlugin plugin) {
        this.plugin = plugin;
    }

    /** Смерть в дуэли не происходит: смертельный урон отменяется и дуэль заканчивается. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        Player p = (Player) e.getEntity();
        Duel d = plugin.getDuels().getDuel(p);
        if (d == null) return;
        if (d.state != Duel.State.ACTIVE) {
            e.setCancelled();
            return;
        }
        boolean lethal = e.getCause() == EntityDamageEvent.DamageCause.VOID
                || p.getHealth() - e.getFinalDamage() <= 0;
        if (!lethal) return;
        e.setCancelled();
        plugin.getDuels().end(d, d.other(p.getUniqueId()), p.getName() + " повержен");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.getDuels().forfeit(e.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!plugin.getDuels().inDuel(p) || p.hasPermission("duel.admin")) return;
        String m = e.getMessage();
        if (!m.startsWith("/")) return;
        String cmd = m.substring(1).split(" ")[0].toLowerCase();
        List<String> allowed = plugin.getConfig().getStringList("settings.allowed-commands");
        for (String a : allowed) if (a.equalsIgnoreCase(cmd)) return;
        e.setCancelled();
        p.sendMessage("§6[Дуэль] §cВо время дуэли команды отключены. Сдаться: §f/duel leave");
    }
}
