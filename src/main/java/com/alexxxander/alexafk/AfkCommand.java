package com.alexxxander.alexafk;

import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

final class AfkCommand implements CommandExecutor, TabCompleter {
    private final AlexAfkPlugin plugin;

    AfkCommand(AlexAfkPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("alexafk.admin")) {
            plugin.sendMessage(sender, "no-permission");
            return true;
        }

        if (args.length == 0) {
            plugin.sendMessage(sender, "command-usage-main", "%label%", label);
            return true;
        }

        if ("reload".equalsIgnoreCase(args[0])) {
            boolean reloaded = plugin.reloadPluginState();
            plugin.sendMessage(sender, reloaded ? "reload-success" : "reload-failed");
            return true;
        }

        if ("outline".equalsIgnoreCase(args[0])) {
            if (!(sender instanceof Player player)) {
                plugin.sendMessage(sender, "player-only");
                return true;
            }
            if (args.length < 2) {
                plugin.sendMessage(sender, "command-usage-outline", "%label%", label);
                return true;
            }

            switch (plugin.toggleOutline(player, args[1])) {
                case ENABLED -> plugin.sendMessage(sender, "outline-enabled");
                case DISABLED -> plugin.sendMessage(sender, "outline-disabled");
                case ARENA_NOT_FOUND -> plugin.sendMessage(sender, "arena-not-found");
            }
            return true;
        }

        plugin.sendMessage(sender, "unknown-subcommand");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("alexafk.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            String input = args[0].toLowerCase();
            return List.of("reload", "outline").stream()
                .filter(option -> option.startsWith(input))
                .toList();
        }
        if (args.length == 2 && "outline".equalsIgnoreCase(args[0])) {
            String input = args[1].toLowerCase();
            return plugin.arenaIds().stream()
                .filter(arenaId -> arenaId.toLowerCase().startsWith(input))
                .toList();
        }
        return List.of();
    }
}
