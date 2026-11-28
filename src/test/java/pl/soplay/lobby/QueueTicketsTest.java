package pl.soplay.lobby;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class QueueTicketsTest {
    private final QueueTickets<Client, String> queue = new QueueTickets<>(client -> client.active);

    @Test
    void waitsInArrivalOrderAndHoldsTheDestinationUntilSwitchCompletes() {
        var first = new Client();
        var second = new Client();
        assertTrue(queue.enter(first, "game"));
        assertTrue(queue.enter(second, "game"));
        assertFalse(queue.enter(second, "different-game"));
        assertTrue(queue.entering(second));
        queue.connected(second, "queue", true, 10);
        queue.connected(first, "queue", true, 12);
        var snapshot = queue.snapshot();
        assertEquals(List.of(second, first), new ArrayList<>(snapshot.keySet()));
        assertFalse(snapshot.get(second).ready(9));
        assertTrue(snapshot.get(second).ready(10));
        assertFalse(queue.permit(second, "game"));
        assertTrue(queue.reserve(second, snapshot.get(second), "game"));
        assertFalse(queue.permit(second, "different-game"));
        assertTrue(queue.permit(second, "game"));
        assertEquals(1, queue.occupied("game"));
        assertEquals(1, queue.inFlight());

        queue.connected(second, "game", false, 0);
        assertEquals(1, queue.occupied("game"));
        assertEquals(0, queue.inFlight());
        assertFalse(queue.permit(second, "game"));

        second.active = false;
        queue.disconnect(second);
        assertFalse(queue.connected(second, "game", false, 0)); // stale event
        assertEquals(0, queue.occupied("game"));
    }

    @Test
    void releasesFailedTransfersAndCancelsGameWithoutAllowingStaleDispatch() {
        var client = new Client();
        queue.enter(client, "game");
        queue.connected(client, "queue", true, 0);
        var ticket = queue.snapshot().get(client);
        assertTrue(queue.reserve(client, ticket, "game"));
        assertFalse(queue.returnToLobby(client));
        assertTrue(queue.fail(client, ticket, false));
        assertEquals(0, queue.occupied("game"));

        assertTrue(queue.reserve(client, ticket, "game"));
        assertTrue(queue.fail(client, ticket, true));
        assertFalse(queue.reserve(client, ticket, "game"));
        var lobbyTicket = queue.snapshot().get(client);
        assertNull(lobbyTicket.target);
        assertTrue(queue.reserve(client, lobbyTicket, "lobby-1"));
        queue.disconnect(client);
        assertEquals(0, queue.occupied("lobby-1"));
        assertFalse(queue.fail(client, lobbyTicket, false));
    }

    private static final class Client {
        boolean active = true;
    }
}
