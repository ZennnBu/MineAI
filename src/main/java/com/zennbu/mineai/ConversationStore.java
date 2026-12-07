package com.zennbu.mineai;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ConversationStore {
    public record Message(String role, String content) {}

    private final JavaPlugin plugin;
    private final File folder;

    public ConversationStore(JavaPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "conversations");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().warning("Could not create conversation storage folder.");
        }
    }

    public synchronized List<Message> load(UUID playerId) {
        File file = file(playerId);
        if (!file.exists()) return new ArrayList<>();
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        List<Message> messages = new ArrayList<>();
        for (String line : yaml.getStringList("messages")) {
            int split = line.indexOf('|');
            if (split <= 0) continue;
            String role = line.substring(0, split);
            String content = line.substring(split + 1);
            if ((role.equals("user") || role.equals("assistant")) && !content.isBlank()) {
                messages.add(new Message(role, content));
            }
        }
        return messages;
    }

    public synchronized void save(UUID playerId, List<Message> messages) {
        YamlConfiguration yaml = new YamlConfiguration();
        List<String> lines = new ArrayList<>();
        for (Message message : messages) {
            String safe = message.content().replace("\n", " ").replace("\r", " ");
            lines.add(message.role() + "|" + safe);
        }
        yaml.set("messages", lines);
        try {
            yaml.save(file(playerId));
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not save conversation for " + playerId + ": " + exception.getMessage());
        }
    }

    public synchronized void clear(UUID playerId) {
        File file = file(playerId);
        if (file.exists() && !file.delete()) {
            plugin.getLogger().warning("Could not clear conversation for " + playerId);
        }
    }

    private File file(UUID playerId) {
        return new File(folder, playerId + ".yml");
    }
}