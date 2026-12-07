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
                sender.sendMessage("MineAI: /mineai status | reload");
                return true;
            }
            switch (args[0].toLowerCase()) {
                case "status" -> {
                    sender.sendMessage("Checking ChatGPT website availability...");
                    websiteStatus.check().whenComplete((result, error) -> Bukkit.getScheduler().runTask(this, () -> {
                        String status = error == null && Boolean.TRUE.equals(result) ? "REACHABLE" : "UNAVAILABLE";
                        sender.sendMessage("ChatGPT website: " + status);
                        sender.sendMessage("Website reachability only; this does not verify login or provide in-game AI chat.");
                    }));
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
        Inventory inventory = Bukkit.createInventory(null, 54, Component.text("MINEAI  •  ASSISTANT", GOLD));
        ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int slot = 0; slot < 54; slot++) inventory.setItem(slot, filler);
        inventory.setItem(4, item(Material.GOLD_INGOT, "✦ MineAI Assistant", List.of("Your personal knowledge companion", "Theme: Black • White • Shiny Gold")));
        inventory.setItem(20, item(Material.WRITABLE_BOOK, "Chat with AI", List.of("Start or continue your conversation", "Click to enter a message")));
        inventory.setItem(22, item(Material.PAPER, "Open ChatGPT Website", List.of("Open the official ChatGPT website", "A website link cannot power in-game AI replies")));
        inventory.setItem(24, item(Material.PAPER, "Website-Only Mode", List.of("ChatGPT opens in your browser", "In-game AI replies are not available from a webpage link alone")));
        inventory.setItem(31, item(Material.LIME_DYE, "Refresh Website Status", List.of("Check whether chatgpt.com responds")));
        inventory.setItem(40, item(Material.CLOCK, "ChatGPT Website Status", List.of("Checking website...", "Click to refresh")));
        inventory.setItem(49, item(Material.BARRIER, "Close", List.of("Close this menu")));
        player.openInventory(inventory);
        refreshWebsiteStatus(player, inventory);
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
            case 31, 40 -> {
                player.sendMessage(Component.text("Checking ChatGPT website...", GOLD));
                refreshWebsiteStatus(player, event.getInventory());
            }
            case 24 -> sendChatGPTLink(player);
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