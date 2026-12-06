package ru.deul;

import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.scheduler.Task;
import ru.deul.gui.FakeInventory;

public class DeulPlugin extends PluginBase {

    private static DeulPlugin instance;
    private ArenaManager arenas;
    private KitManager kits;
    private DuelManager duels;
    private DuelCommand commands;
    private DuelMenus menus;

    public static DeulPlugin getInstance() { return instance; }

    public ArenaManager getArenas() { return arenas; }

    public KitManager getKits() { return kits; }

    public DuelManager getDuels() { return duels; }

    public DuelMenus getMenus() { return menus; }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        FakeInventory.init(this);
        menus = new DuelMenus(this);
        arenas = new ArenaManager(this);
        kits = new KitManager(this);
        duels = new DuelManager(this);
        arenas.load();
        kits.load();
        duels.cleanupLeftovers();
        commands = new DuelCommand(this);
        getServer().getPluginManager().registerEvents(new DuelListener(this), this);
        getServer().getScheduler().scheduleRepeatingTask(this, new Task() {
            @Override
            public void onRun(int currentTick) {
                duels.tick();
            }
        }, 20);
        getServer().getScheduler().scheduleRepeatingTask(this, new Task() {
            @Override
            public void onRun(int currentTick) {
                menus.refresh();
            }
        }, 20);
        getLogger().info("Deul включён. Арен: " + arenas.all().size() + ", китов: " + kits.all().size());
    }

    @Override
    public void onDisable() {
        if (duels != null) duels.shutdown();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("duel")) return false;
        return commands.handle(sender, args);
    }
}
