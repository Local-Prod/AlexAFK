package com.alexxxander.alexafk;

import java.util.List;

record AfkArena(
    String id,
    String displayName,
    CuboidRegion region,
    List<RewardInterval> rewardIntervals
) {
    record RewardInterval(String label, String logName, long intervalSeconds, List<String> commands) {
    }
}
