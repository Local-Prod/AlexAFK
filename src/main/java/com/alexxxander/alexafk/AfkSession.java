package com.alexxxander.alexafk;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class AfkSession {
    private final UUID playerId;
    private final String arenaId;
    private long afkSeconds;
    private final Map<Long, Long> executedCyclesByInterval = new HashMap<>();

    AfkSession(UUID playerId, String arenaId) {
        this.playerId = playerId;
        this.arenaId = arenaId;
    }

    AfkSession(UUID playerId, String arenaId, long afkSeconds, Map<Long, Long> executedCyclesByInterval) {
        this.playerId = playerId;
        this.arenaId = arenaId;
        this.afkSeconds = Math.max(0L, afkSeconds);
        if (executedCyclesByInterval != null && !executedCyclesByInterval.isEmpty()) {
            this.executedCyclesByInterval.putAll(executedCyclesByInterval);
        }
    }

    UUID playerId() {
        return playerId;
    }

    String arenaId() {
        return arenaId;
    }

    long afkSeconds() {
        return afkSeconds;
    }

    void addAfkSeconds(long seconds) {
        afkSeconds += Math.max(0L, seconds);
    }

    long lastExecutedCycle(long intervalSeconds) {
        return executedCyclesByInterval.getOrDefault(intervalSeconds, 0L);
    }

    void markExecuted(long intervalSeconds, long cycle) {
        executedCyclesByInterval.put(intervalSeconds, cycle);
    }

    AfkSession copy() {
        return new AfkSession(playerId, arenaId, afkSeconds, new HashMap<>(executedCyclesByInterval));
    }
}
