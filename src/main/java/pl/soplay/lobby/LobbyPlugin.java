package pl.soplay.lobby;

import com.google.inject.Inject;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.PingOptions;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerPing;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.slf4j.Logger;
import pl.soplay.network.TransferChannel;

@Plugin(id = "soplay-lobby", name = "SoPlay Lobby Queue", version = "1.1.0")
public final class LobbyPlugin {
    private static final MinecraftChannelIdentifier TRANSFER = MinecraftChannelIdentifier.from(TransferChannel.ID);
    private static final PingOptions PING = PingOptions.builder().timeout(Duration.ofSeconds(1)).build();
    private static final Duration PROBE_INTERVAL = Duration.ofSeconds(3);
    private static final long QUEUE_DWELL = Duration.ofSeconds(1).toNanos();
    private static final long FAILURE_BACKOFF = Duration.ofSeconds(5).toNanos();
    private static final Component ROOM_UNAVAILABLE = Component.text("Poczekalnia kolejki jest niedostępna. Spróbuj później.", NamedTextColor.RED);
    private static final Component LEAVE_HELP = Component.text("Użyj /queue leave, aby wrócić do kolejki do lobby.", NamedTextColor.GRAY);
    private final ProxyServer proxy;
    private final Logger logger;
    private final Path config;
    private final QueueTickets<Player, RegisteredServer> tickets = new QueueTickets<>(Player::isActive);
    private final Map<RegisteredServer, Integer> capacity = new ConcurrentHashMap<>();
    private final Map<RegisteredServer, Long> cooldown = new ConcurrentHashMap<>();
    private final AtomicBoolean ticking = new AtomicBoolean();
    private RegisteredServer room;
    private LobbyRouter<Player, RegisteredServer> router;
    private Set<RegisteredServer> lobbies = Set.of();
    private Set<RegisteredServer> destinations = Set.of();
    private int transfersPerSecond;

    @Inject
    public LobbyPlugin(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.config = dataDirectory.resolve("queue.properties");
    }

    @Subscribe
    public void initialize(ProxyInitializeEvent event) {
        var props = new Properties();
        if (Files.exists(config)) {
            try (var reader = Files.newBufferedReader(config)) {
                props.load(reader);
            } catch (IOException | IllegalArgumentException exc) {
                logger.error("Nie można wczytać {}. Używam ustawień domyślnych.", config, exc);
                props.clear();
            }
        }
        room = proxy.getServer(props.getProperty("queue-server", "queue").strip()).orElse(null);
        List<RegisteredServer> pool = proxy.getConfiguration().getAttemptConnectionOrder().stream()
                .map(proxy::getServer).flatMap(Optional::stream).distinct().toList();
        if (room == null || pool.isEmpty() || pool.contains(room)) {
            room = null;
            logger.error("Zarejestruj serwer kolejki poza pulą [servers].try i dodaj do puli przynajmniej jedno lobby.");
            return;
        }
        lobbies = Set.copyOf(pool);
        destinations = proxy.getAllServers().stream()
                .filter(server -> !server.equals(room))
                .collect(Collectors.toUnmodifiableSet());
        router = new LobbyRouter<>(pool, Player::isActive);
        transfersPerSecond = positive(props, "transfers-per-second", 6);
        for (var server : destinations) {
            int limit = positive(props, "capacity." + server.getServerInfo().getName(), 0);
            var checking = new AtomicBoolean();
            proxy.getScheduler().buildTask(this, () -> {
                if (checking.compareAndSet(false, true)) {
                    server.ping(PING).whenComplete((reply, failure) -> {
                        int max = failure != null ? 0 : limit > 0 ? limit :
                                reply.getPlayers().map(ServerPing.Players::getMax).orElse(0);
                        capacity.put(server, max);
                        checking.set(false);
                    });
                }
            }).repeat(PROBE_INTERVAL).schedule();
        }
        proxy.getChannelRegistrar().register(TRANSFER);
        var commands = proxy.getCommandManager();
        commands.register(commands.metaBuilder("queue").plugin(this).build(), (SimpleCommand) invocation -> {
            if (invocation.source() instanceof Player player) {
                var args = invocation.arguments();
                if (args.length == 1 && args[0].equalsIgnoreCase("leave") && tickets.returnToLobby(player)) {
                    player.sendMessage(Component.text("Przeniesiono cię do kolejki do lobby.", NamedTextColor.GREEN));
                } else {
                    player.sendMessage(LEAVE_HELP);
                }
            }
        });
        proxy.getScheduler().buildTask(this, this::tick).repeat(Duration.ofSeconds(1)).schedule();
        logger.info("Kolejka: {}, poczekalnie: {}", room.getServerInfo().getName(),
                pool.stream().map(server -> server.getServerInfo().getName()).toList());
    }

    @Subscribe(priority = Short.MIN_VALUE)
    public void choose(PlayerChooseInitialServerEvent event) {
        if (room == null) {
            event.getPlayer().disconnect(ROOM_UNAVAILABLE);
        }
        event.setInitialServer(room);
    }

    @Subscribe(priority = Short.MIN_VALUE)
    public void preConnect(ServerPreConnectEvent event) {
        var player = event.getPlayer();
        var target = event.getResult().getServer().orElse(null);
        if (target == null) {
            return;
        }
        var current = currentServer(player);
        if (room != null && ((room.equals(target) && (current == null || tickets.entering(player)))
                || (room.equals(current) && tickets.permit(player, target)))) {
            return;
        }
        event.setResult(ServerPreConnectEvent.ServerResult.denied());
        if (room != null && current != null && !room.equals(current) && destinations.contains(target)) {
            enter(player, target);
        }
    }

    @Subscribe
    public void message(PluginMessageEvent event) {
        if (!TRANSFER.equals(event.getIdentifier())) {
            return;
        }
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection source)
                || !(event.getTarget() instanceof Player player)
                || !lobbies.contains(source.getServer())
                || player.getCurrentServer().orElse(null) != source) {
            return;
        }
        var name = TransferChannel.read(event.getData());
        if (name == null) {
            return;
        }
        var target = proxy.getServer(name).filter(destinations::contains).filter(server -> !lobbies.contains(server));
        if (target.isPresent()) {
            enter(player, target.get());
        } else {
            player.sendMessage(Component.text("Ten serwer nie jest skonfigurowany.", NamedTextColor.RED));
        }
    }

    @Subscribe
    public void connected(ServerConnectedEvent event) {
        var player = event.getPlayer();
        if (router == null || !player.isActive()) {
            return;
        }
        var server = event.getServer();
        boolean inRoom = room.equals(server);
        router.connected(player, server);
        if (!tickets.connected(player, server, inRoom, System.nanoTime() + QUEUE_DWELL)) {
            return;
        }
        if (inRoom) {
            player.sendActionBar(Component.text("Dołączono do kolejki", NamedTextColor.AQUA));
        } else if (event.getPreviousServer().filter(room::equals).isPresent()) {
            player.sendActionBar(Component.empty());
        }
    }

    @Subscribe
    public void kicked(KickedFromServerEvent event) {
        if (event.kickedDuringServerConnect()) {
            return;
        }
        if (room == null || room.equals(event.getServer())) {
            event.setResult(KickedFromServerEvent.DisconnectPlayer.create(
                    event.getServerKickReason().orElse(ROOM_UNAVAILABLE)));
            return;
        }
        event.setResult(KickedFromServerEvent.RedirectPlayer.create(room, Component.empty()));
    }

    @Subscribe
    public void disconnected(DisconnectEvent event) {
        tickets.disconnect(event.getPlayer());
        if (router != null) {
            router.clear(event.getPlayer());
        }
    }

    private void enter(Player player, RegisteredServer target) {
        if (!tickets.enter(player, target)) {
            return;
        }
        // Delay past a ServerPreConnectEvent that may have originated this request.
        proxy.getScheduler().buildTask(this, () -> player.createConnectionRequest(room).connect()
                .whenComplete((result, failure) -> {
                    if (failure != null || !result.isSuccessful()) {
                        if (!room.equals(currentServer(player))) {
                            tickets.remove(player);
                            player.sendMessage(ROOM_UNAVAILABLE);
                        }
                    }
                })).delay(Duration.ofMillis(50)).schedule();
    }

    private void tick() {
        if (!ticking.compareAndSet(false, true)) {
            return;
        }
        try {
            long now = System.nanoTime();
            long budget = Math.min(transfersPerSecond, 2L * transfersPerSecond - tickets.inFlight());
            Map<RegisteredServer, Integer> positions = new HashMap<>();
            for (var entry : tickets.snapshot().entrySet()) {
                var player = entry.getKey();
                var ticket = entry.getValue();
                if (!player.isActive() || !ticket.ready(now) || ticket.dispatched() || !room.equals(currentServer(player))) {
                    continue;
                }
                var target = ticket.target;
                int position = positions.merge(target, 1, Integer::sum);
                RegisteredServer destination = null;
                if (budget > 0 && position == 1) {
                    destination = target == null
                            ? router.initialServer(player, server -> canAdmit(server, now))
                            : canAdmit(target, now) ? target : null;
                }
                if (destination != null && tickets.reserve(player, ticket, destination)) {
                    positions.remove(target);
                    budget--;
                    connect(player, ticket, destination);
                } else {
                    if (target == null && destination != null) {
                        router.clear(player);
                    }
                    String name = target == null ? "lobby" : target.getServerInfo().getName();
                    player.sendActionBar(Component.text("Kolejka: " + name + "  •  Pozycja: " + position, NamedTextColor.AQUA));
                }
            }
        } finally {
            ticking.set(false);
        }
    }

    private boolean canAdmit(RegisteredServer server, long now) {
        var until = cooldown.get(server);
        return (until == null || now - until >= 0)
                && tickets.occupied(server) < capacity.getOrDefault(server, 0);
    }

    private void connect(Player player, QueueTickets.Ticket<RegisteredServer> ticket, RegisteredServer destination) {
        player.sendActionBar(Component.text("Łączenie z " + destination.getServerInfo().getName() + "…", NamedTextColor.GREEN));
        player.createConnectionRequest(destination).connect().whenComplete((result, failure) -> {
            if (failure == null && result.isSuccessful()) {
                return;
            }
            var reason = failure == null ? result.getReasonComponent() : Optional.<Component>empty();
            boolean rejected = reason.isPresent() && !lobbies.contains(destination);
            if (!rejected) {
                cooldown.put(destination, System.nanoTime() + FAILURE_BACKOFF);
            }
            if (ticket.target == null) {
                router.clear(player);
            }
            if (tickets.fail(player, ticket, rejected) && rejected) {
                player.sendMessage(reason.orElseThrow());
                player.sendMessage(Component.text("Wracasz do kolejki do lobby.", NamedTextColor.YELLOW));
            }
        });
    }

    private static RegisteredServer currentServer(Player player) {
        return player.getCurrentServer().map(ServerConnection::getServer).orElse(null);
    }

    private int positive(Properties props, String key, int fallback) {
        String value = props.getProperty(key);
        if (value != null) {
            try {
                int number = Integer.parseInt(value.strip());
                if (number > 0) {
                    return number;
                }
            } catch (NumberFormatException ignored) {
                // Report invalid config below.
            }
            logger.warn("Nieprawidłowa wartość {} w {}. Używam {}.", key, config, fallback);
        }
        return fallback;
    }
}
