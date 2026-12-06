package ru.deul;

import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.scheduler.Task;

public class DeulPlugin extends PluginBase {

    private static DeulPlugin instance;
    private ArenaManager arenas;
    private KitManager kits;
    private DuelManager duels;
    private DuelGui gui;
    private DuelCommand commands;

    public static DeulPlugin getInstance() { return instance; }

    public ArenaManager getArenas() { return arenas; }

    public KitManager getKits() { return kits; }

    public DuelManager getDuels() { return duels; }

    public DuelGui getGui() { return gui; }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        arenas = new ArenaManager(this);
        kits = new KitManager(this);
        duels = new DuelManager(this);
        arenas.load();
        kits.load();
        duels.cleanupLeftovers();
        gui = new DuelGui(this);
        commands = new DuelCommand(this);
        getServer().getPluginManager().registerEvents(gui, this);
        getServer().getPluginManager().registerEvents(new DuelListener(this), this);
        getServer().getScheduler().scheduleRepeatingTask(this, new Task() {
            @Override
            public void onRun(int currentTick) {
                duels.tick();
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
