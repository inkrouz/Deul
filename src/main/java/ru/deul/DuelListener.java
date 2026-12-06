package ru.deul;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.event.block.BlockBurnEvent;
import cn.nukkit.event.block.BlockFromToEvent;
import cn.nukkit.event.block.BlockIgniteEvent;
import cn.nukkit.event.block.BlockPlaceEvent;
import cn.nukkit.event.block.BlockSpreadEvent;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.entity.EntityExplodeEvent;
import cn.nukkit.event.inventory.InventoryPickupItemEvent;
import cn.nukkit.event.inventory.InventoryTransactionEvent;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import ru.deul.gui.FakeInventory;
import cn.nukkit.event.player.PlayerBucketEmptyEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import cn.nukkit.event.player.PlayerRespawnEvent;
import cn.nukkit.event.player.PlayerBucketFillEvent;
import cn.nukkit.event.player.PlayerCommandPreprocessEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;

import java.util.ArrayList;
import java.util.List;

public class DuelListener implements Listener {

    private final DeulPlugin plugin;

    public DuelListener(DeulPlugin plugin) {
        this.plugin = plugin;
    }

    // ===================== защита карты (только PvP) =====================

    private boolean protect() {
        return plugin.getConfig().getBoolean("protect.enabled", true);
    }

    /** Действие происходит в дуэли: игрок дуэлянт или мир — копия арены. */
    private boolean inDuelArea(Player p, Level level) {
        if (p != null && plugin.getDuels().inDuel(p)) return true;
        return plugin.getDuels().isDuelLevel(level);
    }

    /** Кастомный предмет (трапка и т.п.): с названием или с одним из тегов из config. */
    private boolean isCustom(Item it) {
        if (it == null || ItemData.isEmpty(it)) return false;
        if (!plugin.getConfig().getBoolean("protect.allow-custom-items", true)) return false;
        if (it.hasCustomName()) return true;
        if (it.hasCompoundTag()) {
            for (String k : plugin.getConfig().getStringList("protect.custom-nbt-keys")) {
                if (it.getNamedTag().contains(k)) return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (!protect()) return;
        if (inDuelArea(e.getPlayer(), e.getBlock().getLevel())) e.setCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!protect()) return;
        if (!inDuelArea(e.getPlayer(), e.getBlock().getLevel())) return;
        if (isCustom(e.getItem())) return;
        e.setCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (!protect()) return;
        if (!inDuelArea(e.getPlayer(), e.getBlockClicked().getLevel())) return;
        if (isCustom(e.getBucket())) return;
        e.setCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (!protect()) return;
        if (!inDuelArea(e.getPlayer(), e.getBlockClicked().getLevel())) return;
        if (isCustom(e.getBucket())) return;
        e.setCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (!protect()) return;
        if (plugin.getDuels().isDuelLevel(e.getBlock().getLevel())) e.setCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (!protect()) return;
        if (plugin.getDuels().isDuelLevel(e.getBlock().getLevel())) e.setCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        if (!protect()) return;
        if (plugin.getDuels().isDuelLevel(e.getBlock().getLevel())) e.setCancelled();
    }

    /** Жидкости не растекаются. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (!protect()) return;
        if (plugin.getDuels().isDuelLevel(e.getBlock().getLevel())) e.setCancelled();
    }

    /** Взрывы не ломают блоки карты (урон по игрокам остаётся). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (!protect()) return;
        if (e.getEntity() == null || !plugin.getDuels().isDuelLevel(e.getEntity().getLevel())) return;
        e.setBlockList(new ArrayList<>());
    }

    // ===================== бой =====================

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

    /**
     * Смерть, которая прошла мимо урона (/kill, kill() плагином): дуэль всё равно заканчивается сразу,
     * вещи не выпадают (лут выбрасывает сама дуэль), игрок возрождается на арене.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Duel d = plugin.getDuels().getDuel(p);
        if (d == null) return;
        e.setKeepInventory(true);
        e.setKeepExperience(true);
        e.setDrops(new Item[0]);
        e.setDeathMessage("");
        plugin.getDuels().rememberDeath(p);
        if (d.state == Duel.State.ACTIVE) {
            plugin.getDuels().end(d, d.other(p.getUniqueId()), p.getName() + " повержен");
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        cn.nukkit.level.Position pos = plugin.getDuels().deathPosition(e.getPlayer());
        if (pos != null) e.setRespawnPosition(pos);
    }

    /** Проигравший не подбирает лут (в режиме своей экипировки). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(InventoryPickupItemEvent e) {
        if (e.getInventory() == null || !(e.getInventory().getHolder() instanceof Player)) return;
        Player p = (Player) e.getInventory().getHolder();
        Duel d = plugin.getDuels().getDuel(p);
        if (d == null || d.kit != null) return;
        if (plugin.getDuels().isLoser(p)) e.setCancelled();
    }

    /** Меню дуэлей: предметы вынуть нельзя, клик по слоту = нажатие кнопки. */
    @EventHandler
    public void onTx(InventoryTransactionEvent e) {
        final Player p = e.getTransaction().getSource();
        for (InventoryAction act : e.getTransaction().getActions()) {
            if (act instanceof SlotChangeAction && ((SlotChangeAction) act).getInventory() instanceof FakeInventory) {
                SlotChangeAction sca = (SlotChangeAction) act;
                final FakeInventory fi = (FakeInventory) sca.getInventory();
                if (fi.isLocked(sca.getSlot())) {
                    e.setCancelled(true);
                    final int slot = sca.getSlot();
                    plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> {
                        fi.click(p, slot);
                        if (p.isOnline() && fi.isOpenBy(p)) {
                            fi.sendContents(p);
                            p.getInventory().sendContents(p);
                            try { p.getCursorInventory().sendContents(p); } catch (Throwable ignored) { }
                        }
                    }, 1);
                    return;
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.getDuels().forfeit(e.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!plugin.getDuels().inDuel(p) || p.isOp() || p.hasPermission("duel.admin")) return;
        String m = e.getMessage();
        if (!m.startsWith("/")) return;
        String cmd = m.substring(1).split(" ")[0].toLowerCase();
        List<String> allowed = plugin.getConfig().getStringList("settings.allowed-commands");
        for (String a : allowed) if (a.equalsIgnoreCase(cmd)) return;
        e.setCancelled();
        p.sendMessage("§6[Дуэль] §cВо время дуэли команды отключены. Сдаться: §f/duel leave");
    }
}
