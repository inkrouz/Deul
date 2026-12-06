package ru.deul;

import java.util.UUID;

/**
 * Точка подключения твоего PvP-режима. Реализуй интерфейс и зарегистрируй:
 * {@code DeulPlugin.getInstance().getDuels().registerMode(new MyMode());}
 * Режим выбирается в форме вызова (если зарегистрировано больше одного) или берётся из settings.default-mode.
 */
public interface DuelMode {
    String getId();

    default String getDisplayName() {
        return getId();
    }

    /** Бой начался (после отсчёта). Можно выдать эффекты, задать правила. */
    default void onStart(Duel duel) {}

    /** Дуэль закончилась. winner = null при ничьей. */
    default void onEnd(Duel duel, UUID winner) {}
}
