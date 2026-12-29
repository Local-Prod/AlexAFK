package com.alexxxander.alexafk;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class AlexAfkPlugin extends JavaPlugin implements Listener {
    private static final DateTimeFormatter LOG_DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter LOG_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private static final net.kyori.adventure.title.Title.Times ZONE_TITLE_TIMES =
        net.kyori.adventure.title.Title.Times.times(
            Duration.ofMillis(300L),
            Duration.ofSeconds(2L),
            Duration.ofMillis(400L)
        );

    private final Map<String, AfkArena> arenas = new LinkedHashMap<>();
    private final Map<UUID, AfkSession> sessions = new HashMap<>();
    private final Map<UUID, String> outlineViewers = new HashMap<>();
    private int trackerTaskId = -1;
    private FileConfiguration langConfig;
    private Path rewardsLogPath;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResourceIfMissing("lang.yml");
        if (!reloadPluginState(false)) {
            getLogger().severe("AlexAFK could not start. Disabling plugin.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        AfkCommand command = new AfkCommand(this);
        if (getCommand("alexafk") != null) {
            getCommand("alexafk").setExecutor(command);
            getCommand("alexafk").setTabCompleter(command);
        }

        getServer().getPluginManager().registerEvents(this, this);
        debug("startup", "AlexAFK enabled with " + arenas.size() + " arena(s).");
    }

    @Override
    public void onDisable() {
        cancelTrackerTask();
        sessions.clear();
        outlineViewers.clear();
        debug("shutdown", "AlexAFK disabled.");
    }

    public synchronized boolean reloadPluginState() {
        return reloadPluginState(true);
    }

    private synchronized boolean reloadPluginState(boolean preserveSessionsOnReload) {
        Map<UUID, AfkSession> previousSessions = copySessions();
        Map<UUID, String> previousOutlineViewers = new HashMap<>(outlineViewers);
        Map<String, AfkArena> previousArenas = new LinkedHashMap<>(arenas);
        FileConfiguration previousLangConfig = langConfig;
        Path previousRewardsLogPath = rewardsLogPath;

        cancelTrackerTask();
        outlineViewers.clear();

        try {
            reloadConfig();
            mergeMissingDefaults(getConfig(), new File(getDataFolder(), "config.yml"), "config.yml");
            saveResourceIfMissing("lang.yml");
            langConfig = loadSupplementalConfig("lang.yml");
            rewardsLogPath = ensureRewardsLogPath();
            loadArenas();
            sessions.clear();
            if (preserveSessionsOnReload) {
                restoreSessionsAfterReload(previousSessions);
            }
            startTrackerTask();
            debug("reload", "Reloaded config with " + arenas.size() + " arena(s).");
            return true;
        } catch (Exception exception) {
            arenas.clear();
            arenas.putAll(previousArenas);
            sessions.clear();
            sessions.putAll(previousSessions);
            outlineViewers.clear();
            outlineViewers.putAll(previousOutlineViewers);
            langConfig = previousLangConfig;
            rewardsLogPath = previousRewardsLogPath;
            if (previousLangConfig != null) {
                startTrackerTask();
            }
            getLogger().severe("Failed to reload AlexAFK: " + exception.getMessage());
            exception.printStackTrace();
            return false;
        }
    }

    String message(String key) {
        String raw = langConfig == null ? key : langConfig.getString("messages." + key, key);
        String prefix = langConfig == null ? "" : langConfig.getString("messages.prefix", "");
        String withPrefix = raw.replace("{prefix}", prefix == null ? "" : prefix);
        if ((prefix == null || prefix.isBlank()) && raw.startsWith("{prefix}")) {
            withPrefix = withPrefix.stripLeading();
        }
        return withPrefix;
    }

    void sendMessage(CommandSender sender, String key) {
        sender.sendMessage(TextUtil.color(message(key)));
    }

    void sendMessage(CommandSender sender, String key, String placeholder, String value) {
        sender.sendMessage(TextUtil.color(TextUtil.applyPlaceholders(message(key), Map.of(placeholder, value))));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
        outlineViewers.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onKick(PlayerKickEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
        outlineViewers.remove(event.getPlayer().getUniqueId());
    }

    private void loadArenas() {
        arenas.clear();

        ConfigurationSection arenasSection = getConfig().getConfigurationSection("arenas");
        if (arenasSection == null) {
            getLogger().warning("No arenas section was found in config.yml.");
            return;
        }

        for (String arenaId : arenasSection.getKeys(false)) {
            ConfigurationSection arenaSection = arenasSection.getConfigurationSection(arenaId);
            if (arenaSection == null) {
                continue;
            }

            if (!arenaSection.getBoolean("enabled", true)) {
                debug("arena", "Skipping disabled arena '" + arenaId + "'.");
                continue;
            }

            String world = TextUtil.safe(arenaSection.getString("world")).trim();
            int[] pos1 = parsePosition(arenaSection.getString("pos1"));
            int[] pos2 = parsePosition(arenaSection.getString("pos2"));
            if (world.isBlank() || pos1 == null || pos2 == null) {
                getLogger().warning("Skipping arena '" + arenaId + "' because world/pos1/pos2 is invalid.");
                continue;
            }

            List<AfkArena.RewardInterval> rewardIntervals = loadRewardIntervals(arenaId, arenaSection.getConfigurationSection("rewards"));
            if (rewardIntervals.isEmpty()) {
                getLogger().warning("Skipping arena '" + arenaId + "' because it has no valid rewards.");
                continue;
            }

            String displayName = arenaSection.getString("display-name", arenaId);
            CuboidRegion region = new CuboidRegion(world, pos1[0], pos2[0], pos1[1], pos2[1], pos1[2], pos2[2]);
            AfkArena arena = new AfkArena(arenaId, displayName, region, rewardIntervals);
            arenas.put(arenaId.toLowerCase(Locale.ROOT), arena);
        }
    }

    private List<AfkArena.RewardInterval> loadRewardIntervals(String arenaId, ConfigurationSection rewardsSection) {
        if (rewardsSection == null) {
            return Collections.emptyList();
        }

        List<AfkArena.RewardInterval> rewardIntervals = new ArrayList<>();
        for (String rewardLabel : rewardsSection.getKeys(false)) {
            long intervalSeconds = DurationParser.parseToSeconds(rewardLabel);
            if (intervalSeconds <= 0L) {
                getLogger().warning("Skipping reward '" + rewardLabel + "' in arena '" + arenaId + "' because the time format is invalid.");
                continue;
            }

            RewardData rewardData = readRewardData(rewardsSection, rewardLabel);
            List<String> commands = rewardData.commands();
            if (commands.isEmpty()) {
                getLogger().warning("Skipping reward '" + rewardLabel + "' in arena '" + arenaId + "' because it has no commands.");
                continue;
            }

            rewardIntervals.add(new AfkArena.RewardInterval(
                rewardLabel,
                rewardData.logName(),
                intervalSeconds,
                List.copyOf(commands)
            ));
        }
        rewardIntervals.sort((first, second) -> Long.compare(first.intervalSeconds(), second.intervalSeconds()));
        return rewardIntervals;
    }

    private RewardData readRewardData(ConfigurationSection rewardsSection, String rewardLabel) {
        String path = rewardLabel;
        if (rewardsSection.isList(path)) {
            List<String> commands = rewardsSection.getStringList(path).stream()
                .map(TextUtil::safe)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList();
            return new RewardData(rewardLabel, commands);
        }

        if (rewardsSection.isString(path)) {
            String single = TextUtil.safe(rewardsSection.getString(path)).trim();
            return single.isBlank()
                ? new RewardData(rewardLabel, Collections.emptyList())
                : new RewardData(rewardLabel, List.of(single));
        }

        ConfigurationSection nestedSection = rewardsSection.getConfigurationSection(path);
        if (nestedSection == null) {
            return new RewardData(rewardLabel, Collections.emptyList());
        }

        String logName = TextUtil.safe(nestedSection.getString("log-name")).trim();
        List<String> commands = nestedSection.isList("commands")
            ? nestedSection.getStringList("commands").stream()
                .map(TextUtil::safe)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList()
            : Collections.emptyList();

        if (commands.isEmpty()) {
            List<String> fallbackCommands = new ArrayList<>();
            for (String key : nestedSection.getKeys(false)) {
                if ("commands".equalsIgnoreCase(key) || "log-name".equalsIgnoreCase(key)) {
                    continue;
                }
                String value = TextUtil.safe(nestedSection.getString(key)).trim();
                if (!value.isBlank()) {
                    fallbackCommands.add(value);
                }
            }
            commands = fallbackCommands;
        }
        return new RewardData(logName.isBlank() ? rewardLabel : logName, commands);
    }

    private int[] parsePosition(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }

        String[] parts = raw.split("\\s*,\\s*");
        if (parts.length != 3) {
            return null;
        }

        try {
            return new int[] {
                Integer.parseInt(parts[0].trim()),
                Integer.parseInt(parts[1].trim()),
                Integer.parseInt(parts[2].trim())
            };
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private void startTrackerTask() {
        trackerTaskId = getServer().getScheduler().runTaskTimer(
            this,
            this::tick,
            20L,
            20L
        ).getTaskId();
    }

    private void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            tickPlayer(player);
        }
        tickOutlineViewers();
    }

    private void tickPlayer(Player player) {
        if (player == null) {
            return;
        }

        AfkArena arena = findArena(player.getLocation());
        if (arena == null) {
            debug(
                "track",
                "Player " + player.getName()
                    + " is not inside a configured AFK arena at "
                    + player.getWorld().getName() + " "
                    + player.getLocation().getBlockX() + ","
                    + player.getLocation().getBlockY() + ","
                    + player.getLocation().getBlockZ()
            );
            endSession(player, true);
            return;
        }

        UUID playerId = player.getUniqueId();
        AfkSession session = sessions.get(playerId);
        if (session == null) {
            startSession(player, arena);
            return;
        }

        if (!session.arenaId().equalsIgnoreCase(arena.id())) {
            endSession(player, true);
            startSession(player, arena);
            return;
        }

        session.addAfkSeconds(1L);
        executeDueRewards(player, arena, session);
        sendActionBar(player, arena, session.afkSeconds());
    }

    private AfkArena findArena(Location location) {
        for (AfkArena arena : arenas.values()) {
            if (arena.region().contains(location)) {
                return arena;
            }
        }
        return null;
    }

    private void executeDueRewards(Player player, AfkArena arena, AfkSession session) {
        for (AfkArena.RewardInterval rewardInterval : arena.rewardIntervals()) {
            long currentCycle = session.afkSeconds() / rewardInterval.intervalSeconds();
            long lastExecutedCycle = session.lastExecutedCycle(rewardInterval.intervalSeconds());
            while (lastExecutedCycle < currentCycle) {
                lastExecutedCycle++;
                executeReward(player, arena, session, rewardInterval);
                session.markExecuted(rewardInterval.intervalSeconds(), lastExecutedCycle);
            }
        }
    }

    private void executeReward(Player player, AfkArena arena, AfkSession session, AfkArena.RewardInterval rewardInterval) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("%player%", player.getName());
        placeholders.put("%uuid%", player.getUniqueId().toString());
        placeholders.put("%world%", player.getWorld().getName());
        placeholders.put("%arena%", arena.id());
        placeholders.put("%arena_display%", TextUtil.color(arena.displayName()));
        placeholders.put("%afk_seconds%", Long.toString(session.afkSeconds()));
        placeholders.put("%afk_minutes%", Long.toString(session.afkSeconds() / 60L));
        placeholders.put("%interval_seconds%", Long.toString(rewardInterval.intervalSeconds()));
        placeholders.put("%interval_label%", rewardInterval.label());

        for (String rawCommand : rewardInterval.commands()) {
            executeRewardCommand(player, rawCommand, placeholders);
        }
        logReward(player, arena, rewardInterval);
        debug("reward", "Executed reward '" + rewardInterval.label() + "' for " + player.getName() + " in arena " + arena.id());
    }

    private void executeRewardCommand(Player player, String rawCommand, Map<String, String> placeholders) {
        RewardAction action = parseRewardAction(rawCommand, placeholders);
        if (action.payload().isBlank()) {
            return;
        }

        logRewardAction(player, action);
        switch (action.mode()) {
            case MESSAGE -> player.sendMessage(TextUtil.color(action.payload()));
            case CONSOLE_COMMAND -> {
                String commandToRun = stripLeadingSlash(action.payload());
                if (!commandToRun.isBlank()) {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), commandToRun);
                }
            }
        }
    }

    private String stripLeadingSlash(String command) {
        String trimmed = TextUtil.safe(command).trim();
        return trimmed.startsWith("/") ? trimmed.substring(1).trim() : trimmed;
    }

    private void cancelTrackerTask() {
        if (trackerTaskId != -1) {
            getServer().getScheduler().cancelTask(trackerTaskId);
            trackerTaskId = -1;
        }
    }

    private Map<UUID, AfkSession> copySessions() {
        Map<UUID, AfkSession> copies = new HashMap<>();
        for (Map.Entry<UUID, AfkSession> entry : sessions.entrySet()) {
            copies.put(entry.getKey(), entry.getValue().copy());
        }
        return copies;
    }

    private void restoreSessionsAfterReload(Map<UUID, AfkSession> previousSessions) {
        if (previousSessions == null || previousSessions.isEmpty()) {
            return;
        }

        for (Map.Entry<UUID, AfkSession> entry : previousSessions.entrySet()) {
            UUID playerId = entry.getKey();
            AfkSession previousSession = entry.getValue();
            if (previousSession == null) {
                continue;
            }

            Player player = Bukkit.getPlayer(playerId);
            if (player == null || !player.isOnline()) {
                continue;
            }

            AfkArena activeArena = findArena(player.getLocation());
            if (activeArena == null || !activeArena.id().equalsIgnoreCase(previousSession.arenaId())) {
                continue;
            }

            sessions.put(playerId, previousSession.copy());
        }
    }

    ToggleOutlineResult toggleOutline(Player player, String arenaId) {
        if (player == null) {
            return ToggleOutlineResult.ARENA_NOT_FOUND;
        }

        String normalizedArenaId = TextUtil.safe(arenaId).trim().toLowerCase(Locale.ROOT);
        AfkArena arena = arenas.get(normalizedArenaId);
        if (arena == null) {
            return ToggleOutlineResult.ARENA_NOT_FOUND;
        }

        UUID playerId = player.getUniqueId();
        if (normalizedArenaId.equalsIgnoreCase(outlineViewers.get(playerId))) {
            outlineViewers.remove(playerId);
            return ToggleOutlineResult.DISABLED;
        }

        outlineViewers.put(playerId, normalizedArenaId);
        renderArenaOutline(player, arena);
        return ToggleOutlineResult.ENABLED;
    }

    Set<String> arenaIds() {
        return new HashSet<>(arenas.keySet());
    }

    private void endSession(Player player) {
        endSession(player, false);
    }

    private void startSession(Player player, AfkArena arena) {
        if (player == null || arena == null) {
            return;
        }

        sessions.put(player.getUniqueId(), new AfkSession(player.getUniqueId(), arena.id()));
        sendZoneFeedback(player, arena, true);
        sendActionBar(player, arena, 0L);
        debug("session", "Started AFK session for " + player.getName() + " in arena " + arena.id());
    }

    private void endSession(Player player, boolean notify) {
        if (player == null) {
            return;
        }

        AfkSession removedSession = sessions.remove(player.getUniqueId());
        if (removedSession != null) {
            if (notify) {
                AfkArena arena = arenas.get(removedSession.arenaId().toLowerCase(Locale.ROOT));
                if (arena != null) {
                    sendZoneFeedback(player, arena, false);
                }
            }
            player.sendActionBar(net.kyori.adventure.text.Component.empty());
        }
    }

    private void sendZoneFeedback(Player player, AfkArena arena, boolean entering) {
        if (player == null || arena == null) {
            return;
        }

        Map<String, String> placeholders = createArenaPlaceholders(player, arena);
        player.showTitle(net.kyori.adventure.title.Title.title(
            TextUtil.component(formatMessage(entering ? "zone-enter-title" : "zone-leave-title", placeholders)),
            TextUtil.component(formatMessage(entering ? "zone-enter-subtitle" : "zone-leave-subtitle", placeholders)),
            ZONE_TITLE_TIMES
        ));
        player.sendMessage(TextUtil.color(formatMessage(entering ? "zone-enter-chat" : "zone-leave-chat", placeholders)));
        getServer().getConsoleSender().sendMessage(
            TextUtil.color(formatMessage(entering ? "zone-enter-console" : "zone-leave-console", placeholders))
        );
    }

    private void sendActionBar(Player player, AfkArena arena, long afkSeconds) {
        ActionBarState actionBarState = buildActionBarState(arena, afkSeconds);
        Map<String, String> placeholders = createArenaPlaceholders(player, arena);
        placeholders.put("%afk_seconds%", Long.toString(afkSeconds));
        placeholders.put("%afk_minutes%", Long.toString(afkSeconds / 60L));
        placeholders.put("%time%", formatClockDuration(afkSeconds));
        placeholders.put("%afk_time%", formatCompactDuration(afkSeconds));
        placeholders.put("%afk_time_hms%", formatClockDuration(afkSeconds));
        placeholders.put("%next_reward%", actionBarState.nextRewardLabel());
        placeholders.put("%next_reward_label%", actionBarState.nextRewardLabel());
        placeholders.put("%next_reward_seconds%", Long.toString(actionBarState.secondsUntilNextReward()));
        placeholders.put("%next_reward_time%", formatCompactDuration(actionBarState.secondsUntilNextReward()));
        placeholders.put("%reward_time_left%", formatCompactDuration(actionBarState.secondsUntilNextReward()));

        String template = migratedActionBarTemplate(message("actionbar-timer"));
        player.sendActionBar(TextUtil.component(TextUtil.applyPlaceholders(template, placeholders)));
    }

    private Map<String, String> createArenaPlaceholders(Player player, AfkArena arena) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("%player%", player == null ? "" : player.getName());
        placeholders.put("%uuid%", player == null ? "" : player.getUniqueId().toString());
        placeholders.put("%world%", player == null ? arena.region().worldName() : player.getWorld().getName());
        placeholders.put("%arena%", arena.id());
        placeholders.put("%arena_display%", arena.displayName());
        return placeholders;
    }

    private String formatMessage(String key, Map<String, String> placeholders) {
        return TextUtil.applyPlaceholders(message(key), placeholders);
    }

    private String migratedActionBarTemplate(String template) {
        String migrated = TextUtil.safe(template);
        if (migrated.contains("%time%") && !migrated.contains("%afk_time%")) {
            migrated = migrated.replace("%time%", "%afk_time%");
        }
        if (!containsAny(migrated, "%reward_time_left%", "%next_reward_time%", "%next_reward_seconds%")) {
            migrated += " &8| &eNext reward: &f%reward_time_left%";
        }
        return migrated;
    }

    private boolean containsAny(String value, String... tokens) {
        String safeValue = TextUtil.safe(value);
        for (String token : tokens) {
            if (!TextUtil.safe(token).isBlank() && safeValue.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private ActionBarState buildActionBarState(AfkArena arena, long afkSeconds) {
        AfkArena.RewardInterval nextReward = null;
        long secondsUntilNextReward = Long.MAX_VALUE;

        for (AfkArena.RewardInterval rewardInterval : arena.rewardIntervals()) {
            long intervalSeconds = rewardInterval.intervalSeconds();
            if (intervalSeconds <= 0L) {
                continue;
            }

            long elapsedInCycle = afkSeconds % intervalSeconds;
            long remaining = elapsedInCycle == 0L ? intervalSeconds : intervalSeconds - elapsedInCycle;
            if (nextReward == null
                || remaining < secondsUntilNextReward
                || (remaining == secondsUntilNextReward && intervalSeconds < nextReward.intervalSeconds())) {
                nextReward = rewardInterval;
                secondsUntilNextReward = remaining;
            }
        }

        if (nextReward == null) {
            return new ActionBarState("", 0L);
        }
        return new ActionBarState(nextReward.label(), secondsUntilNextReward);
    }

    private String formatClockDuration(long totalSeconds) {
        long safeSeconds = Math.max(0L, totalSeconds);
        long hours = safeSeconds / 3600L;
        long minutes = (safeSeconds % 3600L) / 60L;
        long seconds = safeSeconds % 60L;
        return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private String formatCompactDuration(long totalSeconds) {
        long safeSeconds = Math.max(0L, totalSeconds);
        long days = safeSeconds / 86400L;
        long hours = (safeSeconds % 86400L) / 3600L;
        long minutes = (safeSeconds % 3600L) / 60L;
        long seconds = safeSeconds % 60L;

        List<String> parts = new ArrayList<>(4);
        if (days > 0L) {
            parts.add(days + "d");
        }
        if (hours > 0L) {
            parts.add(hours + "h");
        }
        if (minutes > 0L) {
            parts.add(minutes + "m");
        }
        if (seconds > 0L || parts.isEmpty()) {
            parts.add(seconds + "s");
        }
        return String.join(" ", parts);
    }

    private void tickOutlineViewers() {
        if (outlineViewers.isEmpty()) {
            return;
        }

        List<UUID> viewersToRemove = new ArrayList<>();
        for (Map.Entry<UUID, String> entry : outlineViewers.entrySet()) {
            Player viewer = Bukkit.getPlayer(entry.getKey());
            if (viewer == null || !viewer.isOnline()) {
                viewersToRemove.add(entry.getKey());
                continue;
            }

            AfkArena arena = arenas.get(entry.getValue());
            if (arena == null) {
                viewersToRemove.add(entry.getKey());
                continue;
            }

            renderArenaOutline(viewer, arena);
        }

        for (UUID viewerId : viewersToRemove) {
            outlineViewers.remove(viewerId);
        }
    }

    private void renderArenaOutline(Player viewer, AfkArena arena) {
        if (!viewer.getWorld().getName().equalsIgnoreCase(arena.region().worldName())) {
            return;
        }

        CuboidRegion region = arena.region();
        double minX = region.minX();
        double maxX = region.maxX() + 1.0D;
        double minY = region.minY();
        double maxY = region.maxY() + 1.0D;
        double minZ = region.minZ();
        double maxZ = region.maxZ() + 1.0D;
        double spacing = 0.75D;

        spawnParticleLine(viewer, minX, minY, minZ, maxX, minY, minZ, spacing);
        spawnParticleLine(viewer, minX, minY, maxZ, maxX, minY, maxZ, spacing);
        spawnParticleLine(viewer, minX, minY, minZ, minX, minY, maxZ, spacing);
        spawnParticleLine(viewer, maxX, minY, minZ, maxX, minY, maxZ, spacing);

        spawnParticleLine(viewer, minX, maxY, minZ, maxX, maxY, minZ, spacing);
        spawnParticleLine(viewer, minX, maxY, maxZ, maxX, maxY, maxZ, spacing);
        spawnParticleLine(viewer, minX, maxY, minZ, minX, maxY, maxZ, spacing);
        spawnParticleLine(viewer, maxX, maxY, minZ, maxX, maxY, maxZ, spacing);

        spawnParticleLine(viewer, minX, minY, minZ, minX, maxY, minZ, spacing);
        spawnParticleLine(viewer, minX, minY, maxZ, minX, maxY, maxZ, spacing);
        spawnParticleLine(viewer, maxX, minY, minZ, maxX, maxY, minZ, spacing);
        spawnParticleLine(viewer, maxX, minY, maxZ, maxX, maxY, maxZ, spacing);
    }

    private void spawnParticleLine(
        Player viewer,
        double startX,
        double startY,
        double startZ,
        double endX,
        double endY,
        double endZ,
        double spacing
    ) {
        double deltaX = endX - startX;
        double deltaY = endY - startY;
        double deltaZ = endZ - startZ;
        double distance = Math.sqrt(deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ);
        int steps = Math.max(1, (int) Math.ceil(distance / spacing));

        for (int step = 0; step <= steps; step++) {
            double progress = step / (double) steps;
            double x = startX + (deltaX * progress);
            double y = startY + (deltaY * progress);
            double z = startZ + (deltaZ * progress);
            viewer.spawnParticle(Particle.END_ROD, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
    }

    private void mergeMissingDefaults(FileConfiguration target, File file, String fileName) {
        if (target == null || file == null || fileName == null || fileName.isBlank()) {
            return;
        }
        try (InputStream stream = getResource(fileName)) {
            if (stream == null) {
                return;
            }
            YamlConfiguration defaults =
                YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
            for (Map.Entry<String, Object> entry : defaults.getValues(true).entrySet()) {
                String path = entry.getKey();
                if (path == null || path.isBlank() || target.isSet(path)) {
                    continue;
                }
                if (path.equalsIgnoreCase("arenas") || path.toLowerCase(Locale.ROOT).startsWith("arenas.")) {
                    continue;
                }
                target.set(path, entry.getValue());
            }
        } catch (Exception exception) {
            getLogger().warning("Failed to merge defaults for " + fileName + ": " + exception.getMessage());
        }
    }

    private FileConfiguration loadSupplementalConfig(String fileName) {
        File file = new File(getDataFolder(), fileName);
        YamlConfiguration configuration = loadYamlConfiguration(file);
        mergeMissingDefaults(configuration, file, fileName);
        return configuration;
    }

    private void saveResourceIfMissing(String fileName) {
        File file = new File(getDataFolder(), fileName);
        if (!file.exists()) {
            saveResource(fileName, false);
        }
    }

    private YamlConfiguration loadYamlConfiguration(File file) {
        YamlConfiguration configuration = new YamlConfiguration();
        if (file == null || !file.exists()) {
            return configuration;
        }

        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            configuration.load(reader);
        } catch (Exception exception) {
            getLogger().warning("Failed to load " + file.getName() + ": " + exception.getMessage());
        }
        return configuration;
    }

    private Path ensureRewardsLogPath() throws IOException {
        Path path = getDataFolder().toPath().resolve("rewards.log");
        Files.createDirectories(path.getParent());
        if (Files.notExists(path)) {
            Files.createFile(path);
        }
        return path;
    }

    private void logReward(Player player, AfkArena arena, AfkArena.RewardInterval rewardInterval) {
        if (rewardsLogPath == null) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("%date%", now.format(LOG_DATE_FORMAT));
        placeholders.put("%time%", now.format(LOG_TIME_FORMAT));
        placeholders.put("%player%", player.getName());
        placeholders.put("%reward%", rewardInterval.logName());
        placeholders.put("%arena%", arena.id());

        String line = TextUtil.applyPlaceholders(message("reward-log-line"), placeholders) + System.lineSeparator();
        try {
            Files.writeString(
                rewardsLogPath,
                line,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND
            );
        } catch (IOException exception) {
            getLogger().warning("Failed to write reward log: " + exception.getMessage());
        }
    }

    private RewardAction parseRewardAction(String rawCommand, Map<String, String> placeholders) {
        String commandLine = TextUtil.applyPlaceholders(TextUtil.safe(rawCommand).trim(), placeholders).trim();
        if (commandLine.isBlank()) {
            return new RewardAction(RewardActionMode.CONSOLE_COMMAND, "");
        }

        int separatorIndex = commandLine.indexOf(" - ");
        if (separatorIndex > 0) {
            String mode = commandLine.substring(0, separatorIndex).trim().toLowerCase(Locale.ROOT);
            String body = commandLine.substring(separatorIndex + 3).trim();
            if (!body.isBlank()) {
                return switch (mode) {
                    case "message" -> new RewardAction(RewardActionMode.MESSAGE, body);
                    case "console" -> new RewardAction(RewardActionMode.CONSOLE_COMMAND, body);
                    default -> new RewardAction(RewardActionMode.CONSOLE_COMMAND, commandLine);
                };
            }
        }

        return new RewardAction(RewardActionMode.CONSOLE_COMMAND, commandLine);
    }

    private void logRewardAction(Player player, RewardAction action) {
        if (!getConfig().getBoolean("settings.log-reward-actions", true)) {
            return;
        }

        String label = switch (action.mode()) {
            case CONSOLE_COMMAND -> "console";
            case MESSAGE -> "message";
        };
        getLogger().info(
            "Reward action for " + player.getName() + " [" + label + "]: " + TextUtil.plain(action.payload())
        );
    }

    private boolean isDebugEnabled() {
        return getConfig().getBoolean("settings.debug", false);
    }

    private void debug(String area, String message) {
        if (!isDebugEnabled()) {
            return;
        }
        getLogger().info("[AlexAFK DEBUG] " + area + ": " + message);
    }

    enum ToggleOutlineResult {
        ENABLED,
        DISABLED,
        ARENA_NOT_FOUND
    }

    private record ActionBarState(String nextRewardLabel, long secondsUntilNextReward) {
    }

    private record RewardData(String logName, List<String> commands) {
    }

    private record RewardAction(RewardActionMode mode, String payload) {
    }

    private enum RewardActionMode {
        CONSOLE_COMMAND,
        MESSAGE
    }
}
