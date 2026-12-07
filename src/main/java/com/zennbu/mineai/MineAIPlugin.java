package com.zennbu.mineai;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public final class MineAIPlugin extends JavaPlugin implements Listener {
    private static final TextColor GOLD = TextColor.fromHexString("#D8A63C");
    private static final TextColor WHITE = TextColor.fromHexString("#F4F1E8");
    private final Map<UUID, List<ConversationStore.Message>> conversations = new ConcurrentHashMap<>();
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> awaitingInput = new ConcurrentHashMap<>();
    private ConversationStore store;
    private static final String CHATGPT_URL = "https://chatgpt.com/";
    private final ChatGPTWebsiteStatus websiteStatus = new ChatGPTWebsiteStatus();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        store = new ConversationStore(this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("MineAI enabled. ChatGPT website availability mode is active.");
    }

    @Override
    public void onDisable() {
        for (Map.Entry<UUID, List<ConversationStore.Message>> entry : conversations.entrySet()) {
            store.save(entry.getKey(), entry.getValue());
        }
    }

    private List<ConversationStore.Message> history(UUID id) {
        return conversations.computeIfAbsent(id, store::load);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("ai")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Players only.");
                return true;
            }
            if (!player.hasPermission("mineai.use")) {
                player.sendMessage(Component.text("You cannot use MineAI.", NamedTextColor.RED));
                return true;
            }
            openMainMenu(player);
            return true;
        }
        if (command.getName().equalsIgnoreCase("mineai")) {
            if (!sender.hasPermission("mineai.admin")) {
                sender.sendMessage("You do not have permission.");
                return true;
            }
            if (args.length == 0) {
                sender.sendMessage("MineAI: /mineai setlink <https-endpoint> | status | reload");
                return true;
            }
            switch (args[0].toLowerCase()) {
                case "setlink" -> {
                    if (args.length != 2) {
                        sender.sendMessage("Usage: /mineai setlink <full-chat-completions-endpoint>");
                        return true;
                    }
                    getConfig().set("provider.endpoint", args[1]);
                    saveConfig();
                    sender.sendMessage("MineAI endpoint saved. Use /mineai status to check its format.");
                }
                case "status" -> {
                    String endpoint = getConfig().getString("provider.endpoint", "");
                    sender.sendMessage("MineAI endpoint: " + (endpoint.isBlank() ? "NOT CONFIGURED" : "CONFIGURED (not yet tested)"));
                    sender.sendMessage("Keyless mode: enabled; only endpoints that permit unauthenticated requests will work.");
                }
                case "reload" -> {
                    reloadConfig();
                    sender.sendMessage("MineAI configuration reloaded.");
                }
                default -> sender.sendMessage("Usage: /mineai setlink <url> | status | reload");
            }
            return true;
        }
        return false;
    }

    private void openMainMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(null, 54, Component.text("MINEAI  •  ASSISTANT", GOLD));
        ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int slot = 0; slot < 54; slot++) inventory.setItem(slot, filler);
        inventory.setItem(4, item(Material.GOLD_INGOT, "✦ MineAI Assistant", List.of("Your personal knowledge companion", "Theme: Black • White • Shiny Gold")));
        inventory.setItem(20, item(Material.WRITABLE_BOOK, "Chat with AI", List.of("Start or continue your conversation", "Click to enter a message")));
        inventory.setItem(22, item(Material.PAPER, "Open ChatGPT Website", List.of("Open the official ChatGPT website", "A website link cannot power in-game AI replies")));
        inventory.setItem(24, item(Material.CLOCK, "Chat History", List.of("View your recent conversation", "Messages saved privately for you")));
        inventory.setItem(31, item(Material.GOLD_NUGGET, "New Conversation", List.of("Clear your current conversation")));
        inventory.setItem(40, item(Material.CLOCK, "ChatGPT Website Status", List.of("Checking website...", "Click to refresh")));
        inventory.setItem(49, item(Material.BARRIER, "Close", List.of("Close this menu")));
        player.openInventory(inventory);
    }

    private ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name, WHITE));
        if (!lore.isEmpty()) meta.lore(lore.stream().map(line -> Component.text(line, NamedTextColor.GRAY)).toList());
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!event.getView().title().equals(Component.text("MINEAI  •  ASSISTANT", GOLD))) return;
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getInventory().getSize()) return;
        switch (slot) {
            case 20, 22 -> sendChatGPTLink(player);
            case 40 -> {
                player.sendMessage(Component.text("Checking ChatGPT website...", GOLD));
                refreshWebsiteStatus(player, event.getInventory());
            }
            case 24 -> showHistory(player);
            case 31 -> {
                store.clear(player.getUniqueId());
                conversations.put(player.getUniqueId(), new ArrayList<>());
                player.sendMessage(Component.text("Your MineAI conversation was cleared.", GOLD));
                openMainMenu(player);
            }
            case 49 -> player.closeInventory();
            default -> { }
        }
    }

    private void showHistory(Player player) {
        player.closeInventory();
        List<ConversationStore.Message> messages = history(player.getUniqueId());
        player.sendMessage(Component.text("──── MineAI • Recent History ────", GOLD));
        if (messages.isEmpty()) {
            player.sendMessage(Component.text("No messages yet.", NamedTextColor.GRAY));
        } else {
            int start = Math.max(0, messages.size() - 8);
            for (int i = start; i < messages.size(); i++) {
                ConversationStore.Message message = messages.get(i);
                player.sendMessage(Component.text(message.role().equals("user") ? "You: " : "MineAI: ", message.role().equals("user") ? WHITE : GOLD)
                        .append(Component.text(trim(message.content(), 180), NamedTextColor.GRAY)));
            }
        }
        player.sendMessage(Component.text("Use /ai to return to the assistant.", NamedTextColor.GRAY));
    }

    private void requestInput(Player player, String prompt) {
        awaitingInput.put(player.getUniqueId(), true);
        player.closeInventory();
        player.sendMessage(Component.text(prompt, GOLD));
    }

    @EventHandler
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!awaitingInput.remove(id, true)) return;
        event.setCancelled(true);
        String question = event.getMessage().trim();
        Player player = event.getPlayer();
        if (question.equalsIgnoreCase("cancel")) {
            Bukkit.getScheduler().runTask(this, () -> player.sendMessage(Component.text("MineAI input cancelled.", NamedTextColor.GRAY)));
            return;
        }
        int maxLength = getConfig().getInt("chat.max-message-length", 500);
        if (question.isBlank() || question.length() > maxLength) {
            Bukkit.getScheduler().runTask(this, () -> player.sendMessage(Component.text("Message must be between 1 and " + maxLength + " characters.", NamedTextColor.RED)));
            return;
        }
        long now = System.currentTimeMillis();
        long previous = cooldowns.getOrDefault(id, 0L);
        int cooldown = getConfig().getInt("chat.cooldown-seconds", 3);
        if (now - previous < TimeUnit.SECONDS.toMillis(cooldown)) {
            Bukkit.getScheduler().runTask(this, () -> player.sendMessage(Component.text("Please wait before sending another message.", NamedTextColor.RED)));
            return;
        }
        cooldowns.put(id, now);
        List<ConversationStore.Message> conversation = history(id);
        conversation.add(new ConversationStore.Message("user", question));
        trimHistory(conversation);
        store.save(id, conversation);

        String endpoint = getConfig().getString("provider.endpoint", "");
        if (endpoint.isBlank()) {
            Bukkit.getScheduler().runTask(this, () -> player.sendMessage(Component.text("MineAI is not configured yet. Ask an administrator to set a compatible AI endpoint.", NamedTextColor.RED)));
            return;
        }
        List<ConversationStore.Message> snapshot = List.copyOf(conversation);
        String model = getConfig().getString("provider.model", "default");
        int timeout = getConfig().getInt("provider.timeout-seconds", 45);
        Bukkit.getScheduler().runTask(this, () -> player.sendMessage(Component.text("MineAI is thinking...", GOLD)));
        aiClient.ask(endpoint, model, timeout, snapshot).whenComplete((answer, error) -> {
            Bukkit.getScheduler().runTask(this, () -> {
                if (!player.isOnline()) return;
                if (error != null) {
                    player.sendMessage(Component.text("MineAI connection error: " + rootMessage(error), NamedTextColor.RED));
                    return;
                }
                String safeAnswer = trim(answer, getConfig().getInt("chat.max-response-chars", 3000));
                List<ConversationStore.Message> current = history(id);
                current.add(new ConversationStore.Message("assistant", safeAnswer));
                trimHistory(current);
                store.save(id, current);
                player.sendMessage(Component.text("✦ MineAI", GOLD));
                for (String line : wrap(safeAnswer, 240)) {
                    player.sendMessage(Component.text(line, WHITE));
                }
                player.sendMessage(Component.text("Use /ai to open your assistant again.", NamedTextColor.GRAY));
            });
        });
    }

    private void sendChatGPTLink(Player player) {
        player.sendMessage(Component.text("MineAI • ChatGPT", GOLD));
        player.sendMessage(Component.text("Open ChatGPT in your browser to chat. This website link does not provide in-game AI replies.", WHITE));
        player.sendMessage(Component.text("Click here to open ChatGPT", GOLD).clickEvent(ClickEvent.openUrl(CHATGPT_URL)));
    }

    private void refreshWebsiteStatus(Player player, Inventory inventory) {
        websiteStatus.check().whenComplete((reachable, error) -> Bukkit.getScheduler().runTask(this, () -> {
            if (!player.isOnline() || !player.getOpenInventory().getTopInventory().equals(inventory)) return;
            boolean online = error == null && Boolean.TRUE.equals(reachable);
            inventory.setItem(40, item(online ? Material.LIME_DYE : Material.REDSTONE,
                    online ? "ChatGPT Website Reachable" : "ChatGPT Website Unavailable",
                    List.of(online ? "Public website responded." : "Could not reach chatgpt.com.",
                            "This does not verify login or AI access.", "Click to refresh status.")));
        }));
    }

    private void trimHistory(List<ConversationStore.Message> messages) {
        int max = Math.max(4, getConfig().getInt("chat.max-history-messages", 24));
        while (messages.size() > max) messages.remove(0);
    }

    private String trim(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        String remaining = text.replace("\r", "");
        while (remaining.length() > width) {
            int split = remaining.lastIndexOf(' ', width);
            if (split < 1) split = width;
            lines.add(remaining.substring(0, split));
            remaining = remaining.substring(Math.min(split + 1, remaining.length()));
        }
        if (!remaining.isBlank()) lines.add(remaining);
        return lines;
    }

    private String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        return cause.getMessage() == null ? "Unknown error" : cause.getMessage();
    }
}