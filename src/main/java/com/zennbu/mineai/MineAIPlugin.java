package com.zennbu.mineai;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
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
    private static final String MENU_TITLE = "MINEAI  •  ASSISTANT";

    private final Map<UUID, List<ConversationStore.Message>> conversations = new ConcurrentHashMap<>();
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> awaitingInput = new ConcurrentHashMap<>();
    private ConversationStore store;
    private ChatBackendClient backend;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        store = new ConversationStore(this);
        backend = new ChatBackendClient();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("MineAI enabled. In-game chat backend integration is ready.");
    }

    @Override
    public void onDisable() {
        if (store != null) {
            for (Map.Entry<UUID, List<ConversationStore.Message>> entry : conversations.entrySet()) {
                store.save(entry.getKey(), entry.getValue());
            }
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
                sender.sendMessage("MineAI: /mineai status | reload");
                return true;
            }
            switch (args[0].toLowerCase()) {
                case "status" -> {
                    String url = getConfig().getString("backend.url", "");
                    sender.sendMessage("Checking MineAI backend...");
                    if (url.isBlank()) {
                        sender.sendMessage("Backend: NOT CONFIGURED (set backend.url in config.yml)");
                    } else {
                        backend.check(url).thenAccept(status -> Bukkit.getScheduler().runTask(this,
                                () -> sender.sendMessage("MineAI backend: " + status)));
                    }
                }
                case "reload" -> {
                    reloadConfig();
                    sender.sendMessage("MineAI configuration reloaded.");
                }
                default -> sender.sendMessage("Usage: /mineai status | reload");
            }
            return true;
        }
        return false;
    }

    private void openMainMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(null, 54, Component.text(MENU_TITLE, GOLD));
        ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int slot = 0; slot < 54; slot++) inventory.setItem(slot, filler);
        inventory.setItem(4, item(Material.GOLD_INGOT, "✦ MineAI Assistant",
                List.of("Private AI chat inside Minecraft", "Black • White • Shiny Gold")));
        inventory.setItem(20, item(Material.WRITABLE_BOOK, "Start Conversation",
                List.of("Click, then type your message in chat", "AI replies will appear in Minecraft chat")));
        inventory.setItem(22, item(Material.BOOK, "Conversation History",
                List.of("View your recent private messages")));
        inventory.setItem(24, item(Material.BARRIER, "Clear Conversation",
                List.of("Erase your saved MineAI conversation")));
        inventory.setItem(31, item(Material.LIME_DYE, "Refresh Backend Status",
                List.of("Check your configured MineAI backend")));
        inventory.setItem(40, item(Material.CLOCK, "Backend Status", List.of("Checking backend...")));
        inventory.setItem(49, item(Material.BARRIER, "Close", List.of("Close this menu")));
        player.openInventory(inventory);
        refreshBackendStatus(player, inventory);
    }

    private ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name, WHITE));
        if (!lore.isEmpty()) {
            meta.lore(lore.stream().map(line -> Component.text(line, NamedTextColor.GRAY)).toList());
        }
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!event.getView().title().equals(Component.text(MENU_TITLE, GOLD))) return;
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getInventory().getSize()) return;

        switch (slot) {
            case 20 -> requestInput(player, "✦ MineAI • Type your message in chat. Type 'cancel' to stop.");
            case 22 -> showHistory(player);
            case 24 -> {
                conversations.remove(player.getUniqueId());
                store.clear(player.getUniqueId());
                player.sendMessage(Component.text("Your MineAI conversation has been cleared.", GOLD));
                openMainMenu(player);
            }
            case 31, 40 -> refreshBackendStatus(player, event.getInventory());
            case 49 -> player.closeInventory();
            default -> { }
        }
    }

    @EventHandler
    @SuppressWarnings("deprecation")
    public void onAsyncPlayerChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (!awaitingInput.remove(id, true)) return;
        event.setCancelled(true);
        String message = event.getMessage() == null ? "" : event.getMessage().trim();
        Bukkit.getScheduler().runTask(this, () -> processChatInput(player, message));
    }

    private void processChatInput(Player player, String message) {
        if (!player.isOnline()) return;
        if (message.equalsIgnoreCase("cancel")) {
            player.sendMessage(Component.text("MineAI input cancelled.", NamedTextColor.GRAY));
            return;
        }
        if (message.isBlank()) {
            player.sendMessage(Component.text("Message cannot be empty. Click Start Conversation again.", NamedTextColor.RED));
            return;
        }

        int maxLength = Math.max(50, getConfig().getInt("chat.max-message-length", 500));
        if (message.length() > maxLength) {
            player.sendMessage(Component.text("Message too long. Maximum: " + maxLength + " characters.", NamedTextColor.RED));
            return;
        }

        long cooldown = Math.max(0, getConfig().getLong("chat.cooldown-seconds", 3));
        long now = System.currentTimeMillis();
        long previous = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - previous < TimeUnit.SECONDS.toMillis(cooldown)) {
            player.sendMessage(Component.text("Please wait before sending another MineAI message.", NamedTextColor.RED));
            return;
        }
        cooldowns.put(player.getUniqueId(), now);

        String url = getConfig().getString("backend.url", "").trim();
        String token = getConfig().getString("backend.token", "").trim();
        if (url.isBlank() || token.isBlank()) {
            player.sendMessage(Component.text("MineAI backend is not configured. Ask an admin to set backend.url and backend.token.", NamedTextColor.RED));
            return;
        }

        List<ConversationStore.Message> messages = history(player.getUniqueId());
        messages.add(new ConversationStore.Message("user", message));
        trimHistory(messages);
        store.save(player.getUniqueId(), messages);
        player.sendMessage(Component.text("✦ MineAI is thinking...", GOLD));

        backend.ask(url, token, player.getUniqueId(), List.copyOf(messages))
                .whenComplete((reply, error) -> Bukkit.getScheduler().runTask(this, () -> {
                    if (!player.isOnline()) return;
                    if (error != null) {
                        player.sendMessage(Component.text("MineAI error: " + rootMessage(error), NamedTextColor.RED));
                        return;
                    }
                    messages.add(new ConversationStore.Message("assistant", reply));
                    trimHistory(messages);
                    store.save(player.getUniqueId(), messages);
                    player.sendMessage(Component.text("✦ MineAI", GOLD)
                            .append(Component.text(": " + reply, WHITE)));
                }));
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
                boolean user = message.role().equals("user");
                player.sendMessage(Component.text(user ? "You: " : "MineAI: ", user ? WHITE : GOLD)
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

    private void refreshBackendStatus(Player player, Inventory inventory) {
        String url = getConfig().getString("backend.url", "").trim();
        if (url.isBlank()) {
            inventory.setItem(40, item(Material.REDSTONE, "Backend Not Configured",
                    List.of("Set backend.url in config.yml", "Then set backend.token securely")));
            return;
        }
        inventory.setItem(40, item(Material.YELLOW_DYE, "Checking Backend...",
                List.of("Contacting your MineAI backend")));
        backend.check(url).thenAccept(status -> Bukkit.getScheduler().runTask(this, () -> {
            if (!player.isOnline() || !player.getOpenInventory().getTopInventory().equals(inventory)) return;
            boolean online = status.startsWith("ONLINE");
            inventory.setItem(40, item(online ? Material.LIME_DYE : Material.REDSTONE,
                    "Backend: " + status, List.of("Checks backend reachability and AI key setup", "Click refresh to check again")));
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

    private String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        return cause.getMessage() == null ? "Unknown error" : cause.getMessage();
    }
}
