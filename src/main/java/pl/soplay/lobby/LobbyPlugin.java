package pl.soplay.lobby;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.PingOptions;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

@Plugin(id = "soplay-lobby", name = "SoPlay Lobby", version = "1.0.0")
public final class LobbyPlugin {
    private static final PingOptions PING = PingOptions.builder().timeout(Duration.ofSeconds(1)).build();
    private static final Component UNAVAILABLE = Component.text("Brak dostępnych poczekalni. Spróbuj ponownie później.");
    private final ProxyServer proxy;
    private final Logger logger;

    @Inject
    public LobbyPlugin(ProxyServer proxy, Logger logger) {
        this.proxy = proxy;
        this.logger = logger;
    }

    @Subscribe
    public void initialize(ProxyInitializeEvent event) {
        var servers = proxy.getConfiguration().getAttemptConnectionOrder().stream()
                .map(proxy::getServer)
                .flatMap(Optional::stream)
                .distinct()
                .toList();
        if (servers.isEmpty()) {
            logger.error("Brak poczekalni. Dodaj serwery do [servers].try w velocity.toml.");
            return;
        }

        var router = new LobbyRouter<Player, RegisteredServer>(servers, Player::isActive);
        proxy.getEventManager().register(this, new LoginRouting(router));
        for (var server : servers) {
            var checking = new AtomicBoolean();
            proxy.getScheduler().buildTask(this, () -> {
                if (checking.compareAndSet(false, true)) {
                    server.ping(PING).whenComplete((reply, failure) -> {
                        router.available(server, failure == null);
                        checking.set(false);
                    });
                }
            }).repeat(Duration.ofSeconds(3)).schedule();
        }
        logger.info("Rozdzielanie logowań między poczekalnie: {}",
                servers.stream().map(server -> server.getServerInfo().getName()).toList());
    }

    public static final class LoginRouting {
        private final LobbyRouter<Player, RegisteredServer> router;

        LoginRouting(LobbyRouter<Player, RegisteredServer> router) {
            this.router = router;
        }

        @Subscribe
        public void choose(PlayerChooseInitialServerEvent event) {
            event.setInitialServer(router.initialServer(event.getPlayer()));
        }

        @Subscribe
        public void kick(KickedFromServerEvent event) {
            var retry = router.retry(event.getPlayer(), event.getServer());
            if (!retry.handled()) {
                return;
            }
            if (retry.next() != null) {
                event.setResult(KickedFromServerEvent.RedirectPlayer.create(retry.next(), Component.empty()));
            } else if (!(event.getResult() instanceof KickedFromServerEvent.DisconnectPlayer)) {
                event.setResult(KickedFromServerEvent.DisconnectPlayer.create(
                        event.getServerKickReason().orElse(UNAVAILABLE)));
            }
        }

        @Subscribe
        public void connected(ServerConnectedEvent event) {
            router.connected(event.getPlayer(), event.getServer());
        }

        @Subscribe
        public void disconnected(DisconnectEvent event) {
            router.clear(event.getPlayer());
        }
    }
}
