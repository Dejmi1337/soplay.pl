package pl.soplay.lobby;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class LobbyRouterTest {
    private final LobbyRouter<Client, String> router = new LobbyRouter<>(
            List.of("lobby-1", "lobby-2"), client -> client.active);

    @Test
    void concurrentLoginsReserveRoomBeforeTheBackendConfirms() throws Exception {
        var logins = IntStream.range(0, 100)
                .<Callable<String>>mapToObj(i -> () -> router.initialServer(new Client()))
                .toList();
        try (var executor = Executors.newFixedThreadPool(8)) {
            int first = 0;
            int second = 0;
            for (var result : executor.invokeAll(logins)) {
                switch (result.get()) {
                    case "lobby-1" -> first++;
                    case "lobby-2" -> second++;
                    default -> fail("Niezarejestrowana poczekalnia");
                }
            }
            assertEquals(50, first);
            assertEquals(50, second);
        }
    }

    @Test
    void countsConnectedPlayersAndFreesRoomOnTransferAndDisconnect() {
        var first = new Client();
        var second = new Client();
        router.connected(first, router.initialServer(first));
        router.connected(second, router.initialServer(second));
        assertEquals("lobby-1", router.initialServer(new Client()));

        router.connected(second, "minigames");
        var waiting = new Client();
        assertEquals("lobby-2", router.initialServer(waiting));
        router.clear(waiting);
        assertEquals("lobby-2", router.initialServer(new Client()));

        first.active = false;
        router.clear(first);
        router.connected(first, "lobby-1"); // A late connection event must not restore the count.
        var reconnect = new Client();
        assertEquals("lobby-1", router.initialServer(reconnect));
        assertEquals("lobby-1", router.initialServer(reconnect));
    }

    @Test
    void retriesEachLobbyAtMostOnceAndDoesNotInterceptKicksAfterJoin() {
        var client = new Client();
        assertEquals("lobby-1", router.initialServer(client));
        assertEquals(new LobbyRouter.Retry<>(true, "lobby-2"), router.retry(client, "lobby-1"));
        assertEquals(new LobbyRouter.Retry<>(true, null), router.retry(client, "lobby-2"));

        var next = new Client();
        assertEquals("lobby-1", router.initialServer(next));
        router.connected(next, "lobby-1");
        assertFalse(router.retry(next, "lobby-1").handled());
    }

    @Test
    void excludesUnreachableLobbiesAndAllowsThemBackAfterRecovery() {
        router.available("lobby-1", false);
        assertEquals("lobby-2", router.initialServer(new Client()));
        router.available("lobby-2", false);
        assertNull(router.initialServer(new Client()));
        router.available("lobby-1", true);
        assertEquals("lobby-1", router.initialServer(new Client()));
    }

    private static final class Client {
        boolean active = true;
    }
}
