package ru.deul;

import cn.nukkit.event.Event;
import cn.nukkit.event.HandlerList;

import java.util.UUID;

public class DuelEndEvent extends Event {
    private static final HandlerList handlers = new HandlerList();

    public static HandlerList getHandlers() {
        return handlers;
    }

    private final Duel duel;
    private final UUID winner;

    public DuelEndEvent(Duel duel, UUID winner) {
        this.duel = duel;
        this.winner = winner;
    }

    public Duel getDuel() {
        return duel;
    }

    /** null = ничья. */
    public UUID getWinner() {
        return winner;
    }
}
