package pl.soplay.paper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import pl.soplay.network.TransferChannel;

public final class LobbyPaperPlugin extends JavaPlugin implements Listener {
    private static final long CLICK_COOLDOWN = Duration.ofMillis(750).toNanos();
    private final Map<UUID, Destination> npcs = new HashMap<>();
    private final List<Entity> decorations = new ArrayList<>();
    private final Map<UUID, Long> lastClick = new HashMap<>();
    private final List<Destination> destinations = new ArrayList<>();
    private World world;
    private Location spawn;
    private Inventory menu;
    private LobbySidebar sidebar;
    private NamespacedKey selector;
    private boolean queue;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        queue = getConfig().getString("role", "lobby").equalsIgnoreCase("queue");
        world = getServer().getWorlds().getFirst();
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        world.setTime(queue ? 18000 : 1000);
        spawn = LobbyMap.build(world, queue);

        if (!queue) {
            selector = new NamespacedKey(this, "selector");
            loadDestinations();
            buildMenu();
            buildNpcs();
            sidebar = new LobbySidebar(getServer());
            sidebar.population(getServer().getOnlinePlayers().size());
            getServer().getMessenger().registerOutgoingPluginChannel(this, TransferChannel.ID);
            getServer().getScheduler().runTaskTimer(this, () -> {
                if (!getServer().getOnlinePlayers().isEmpty()) {
                    sidebar.animate();
                }
            }, 10, 10);
        }
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        decorations.forEach(Entity::remove);
        if (world != null) {
            world.removePluginChunkTickets(this);
        }
    }

    private void loadDestinations() {
        var section = getConfig().getConfigurationSection("servers");
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            if (!TransferChannel.valid(id) || !section.isConfigurationSection(id)) {
                getLogger().warning("Pomijam nieprawidłowy wpis serwera: " + id);
                continue;
            }
            String label = section.getString(id + ".label", id);
            var icon = Material.matchMaterial(section.getString(id + ".icon", "COMPASS"));
            if (destinations.size() == 54) {
                getLogger().warning("Menu mieści 54 serwery; pozostałe wpisy pominięto.");
                break;
            }
            destinations.add(new Destination(id, label, icon == null || !icon.isItem() || icon.isAir()
                    ? Material.COMPASS : icon));
        }
    }

    private void buildMenu() {
        int rows = Math.max(1, (destinations.size() + 8) / 9);
        menu = getServer().createInventory(null, 9 * rows, Component.text("Wybierz serwer gry"));
        for (int i = 0; i < destinations.size(); i++) {
            var destination = destinations.get(i);
            var item = org.bukkit.inventory.ItemStack.of(destination.icon());
            item.editMeta(meta -> {
                meta.displayName(Component.text(destination.label(), NamedTextColor.AQUA)
                        .decoration(TextDecoration.ITALIC, false));
                meta.lore(List.of(Component.text("Kliknij, aby dołączyć do kolejki", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
            });
            menu.setItem(i, item);
        }
    }

    private void buildNpcs() {
        int count = Math.min(5, destinations.size());
        for (int i = 0; i < count; i++) {
            var target = destinations.get(i);
            var place = new Location(world, 0.5 + (i - (count - 1) / 2.0) * 3, LobbyMap.FLOOR + 1, -7.5);
            world.addPluginChunkTicket(place.getBlockX() >> 4, place.getBlockZ() >> 4, this);
            var npc = world.spawn(place, Villager.class, villager -> {
                villager.setAI(false);
                villager.setGravity(false);
                villager.setInvulnerable(true);
                villager.setCollidable(false);
                villager.setSilent(true);
                villager.setPersistent(false);
                villager.setProfession(Villager.Profession.LIBRARIAN);
            });
            var hitbox = world.spawn(place, Interaction.class, interaction -> {
                interaction.setInteractionWidth(1.25f);
                interaction.setInteractionHeight(2.1f);
                interaction.setResponsive(true);
                interaction.setPersistent(false);
            });
            var text = world.spawn(place.clone().add(0, 2.25, 0), TextDisplay.class, display -> {
                display.text(Component.text(target.label(), NamedTextColor.AQUA, TextDecoration.BOLD)
                        .append(Component.newline()).append(Component.text("Kliknij, aby zagrać", NamedTextColor.WHITE)));
                display.setBillboard(Display.Billboard.CENTER);
                display.setShadowed(true);
                display.setViewRange(0.5f);
                display.setPersistent(false);
            });
            decorations.addAll(List.of(npc, hitbox, text));
            npcs.put(npc.getUniqueId(), target);
            npcs.put(hitbox.getUniqueId(), target);
        }
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        event.joinMessage(null);
        var player = event.getPlayer();
        player.teleport(spawn);
        player.setGameMode(GameMode.ADVENTURE);
        player.setFireTicks(0);
        player.setFoodLevel(20);
        player.setPlayerWeather(WeatherType.CLEAR);
        player.getInventory().clear();
        if (!queue) {
            var compass = org.bukkit.inventory.ItemStack.of(Material.COMPASS);
            compass.editMeta(meta -> {
                meta.displayName(Component.text("Wybierz serwer", NamedTextColor.AQUA)
                        .decoration(TextDecoration.ITALIC, false));
                meta.getPersistentDataContainer().set(selector, PersistentDataType.BYTE, (byte) 1);
            });
            player.getInventory().setItem(4, compass);
            player.getInventory().setHeldItemSlot(4);
            sidebar.show(player);
            sidebar.population(getServer().getOnlinePlayers().size());
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        event.quitMessage(null);
        lastClick.remove(event.getPlayer().getUniqueId());
        if (sidebar != null) {
            sidebar.population(Math.max(0, getServer().getOnlinePlayers().size() - 1));
        }
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent event) {
        event.setRespawnLocation(spawn);
    }

    @EventHandler(ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        if (event.getTo().getY() < LobbyMap.FLOOR - 8) {
            event.setTo(spawn);
        }
    }

    @EventHandler
    public void interact(PlayerInteractEvent event) {
        event.setCancelled(true);
        var item = event.getItem();
        if (!queue && event.getHand() == EquipmentSlot.HAND
                && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)
                && item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(selector, PersistentDataType.BYTE)) {
            if (destinations.isEmpty()) {
                event.getPlayer().sendMessage(Component.text("Brak skonfigurowanych gier.", NamedTextColor.YELLOW));
            } else {
                event.getPlayer().openInventory(menu);
            }
        }
    }

    @EventHandler
    public void interactEntity(PlayerInteractEntityEvent event) {
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            var target = npcs.get(event.getRightClicked().getUniqueId());
            if (target != null) {
                select(event.getPlayer(), target);
            }
        }
    }

    @EventHandler
    public void interactAtEntity(PlayerInteractAtEntityEvent event) {
        interactEntity(event);
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (menu != null && event.getView().getTopInventory().equals(menu)
                && event.getWhoClicked() instanceof Player player && slot >= 0 && slot < destinations.size()) {
            var destination = destinations.get(slot);
            // Paper forbids closing an inventory from inside its click handler.
            getServer().getScheduler().runTask(this, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(menu)) {
                    player.closeInventory();
                    select(player, destination);
                }
            });
        }
    }

    private void select(Player player, Destination destination) {
        long now = System.nanoTime();
        var previous = lastClick.get(player.getUniqueId());
        if (previous != null && now - previous < CLICK_COOLDOWN) {
            return;
        }
        lastClick.put(player.getUniqueId(), now);
        player.sendPluginMessage(this, TransferChannel.ID, destination.id().getBytes(StandardCharsets.US_ASCII));
    }

    @EventHandler public void drag(InventoryDragEvent event) { event.setCancelled(true); }
    @EventHandler public void drop(PlayerDropItemEvent event) { event.setCancelled(true); }
    @EventHandler public void pickup(EntityPickupItemEvent event) { event.setCancelled(true); }
    @EventHandler public void swap(PlayerSwapHandItemsEvent event) { event.setCancelled(true); }
    @EventHandler public void breakBlock(BlockBreakEvent event) { event.setCancelled(true); }
    @EventHandler public void place(BlockPlaceEvent event) { event.setCancelled(true); }
    @EventHandler public void damage(EntityDamageEvent event) { event.setCancelled(true); }
    @EventHandler public void hunger(FoodLevelChangeEvent event) { event.setCancelled(true); }

    private record Destination(String id, String label, Material icon) {}
}
