package ru.deul;

import cn.nukkit.event.Event;
import cn.nukkit.event.HandlerList;

public class DuelStartEvent extends Event {
    private static final HandlerList handlers = new HandlerList();

    public static HandlerList getHandlers() {
        return handlers;
    }

    private final Duel duel;

    public DuelStartEvent(Duel duel) {
        this.duel = duel;
    }

    public Duel getDuel() {
        return duel;
    }
}
