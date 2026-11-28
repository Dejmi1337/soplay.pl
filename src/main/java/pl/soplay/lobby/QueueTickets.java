package pl.soplay.lobby;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/** FIFO within each destination. A player occupies at most one ticket and one reservation. */
final class QueueTickets<P, S> {
    private final Map<P, Ticket<S>> tickets = new LinkedHashMap<>();
    private final Map<S, Integer> pending = new HashMap<>();
    private final Map<P, S> connected = new HashMap<>();
    private final Map<S, Integer> population = new HashMap<>();
    private final Predicate<P> isActive;
    private int inFlight;

    QueueTickets(Predicate<P> isActive) {
        this.isActive = isActive;
    }

    synchronized boolean enter(P player, S target) {
        if (!isActive.test(player) || tickets.containsKey(player)) {
            return false;
        }
        tickets.put(player, new Ticket<>(target));
        return true;
    }

    synchronized boolean entering(P player) {
        var ticket = tickets.get(player);
        return ticket != null && !ticket.ready;
    }

    synchronized boolean connected(P player, S server, boolean isRoom, long readyAt) {
        if (!isActive.test(player)) {
            return false;
        }
        clearPopulation(player);
        connected.put(player, server);
        population.merge(server, 1, Integer::sum);
        if (!isRoom) {
            remove(player);
            return true;
        }
        var ticket = tickets.computeIfAbsent(player, ignored -> new Ticket<>(null));
        ticket.readyAt = readyAt;
        ticket.ready = true;
        // Entering connections may finish out of order. FIFO starts when the player reaches the room.
        tickets.remove(player);
        tickets.put(player, ticket);
        return true;
    }

    synchronized Map<P, Ticket<S>> snapshot() {
        return tickets.isEmpty() ? Map.of() : new LinkedHashMap<>(tickets);
    }

    synchronized boolean reserve(P player, Ticket<S> ticket, S server) {
        if (tickets.get(player) != ticket || !ticket.ready || ticket.admitted != null) {
            return false;
        }
        ticket.admitted = server;
        pending.merge(server, 1, Integer::sum);
        inFlight++;
        return true;
    }

    synchronized boolean permit(P player, S server) {
        var ticket = tickets.get(player);
        return ticket != null && server.equals(ticket.admitted);
    }

    synchronized int occupied(S server) {
        return pending.getOrDefault(server, 0) + population.getOrDefault(server, 0);
    }

    synchronized int inFlight() {
        return inFlight;
    }

    synchronized boolean fail(P player, Ticket<S> ticket, boolean backToLobby) {
        if (tickets.get(player) != ticket || ticket.admitted == null) {
            return false;
        }
        release(ticket);
        if (backToLobby) {
            returnToLobby(player);
        }
        return true;
    }

    synchronized boolean returnToLobby(P player) {
        var ticket = tickets.get(player);
        if (ticket == null || ticket.target == null || ticket.admitted != null) {
            return false;
        }
        tickets.remove(player);
        var lobby = new Ticket<S>(null);
        lobby.ready = ticket.ready;
        lobby.readyAt = ticket.readyAt;
        tickets.put(player, lobby);
        return true;
    }

    synchronized void remove(P player) {
        var ticket = tickets.remove(player);
        if (ticket != null && ticket.admitted != null) {
            release(ticket);
        }
    }

    synchronized void disconnect(P player) {
        remove(player);
        clearPopulation(player);
    }

    private void clearPopulation(P player) {
        var previous = connected.remove(player);
        if (previous != null) {
            decrement(population, previous);
        }
    }

    private void release(Ticket<S> ticket) {
        decrement(pending, ticket.admitted);
        inFlight--;
        ticket.admitted = null;
    }

    private void decrement(Map<S, Integer> counts, S server) {
        counts.computeIfPresent(server, (ignored, count) -> count == 1 ? null : count - 1);
    }

    static final class Ticket<S> {
        final S target; // null means any lobby in the pool
        private volatile long readyAt;
        private volatile boolean ready;
        private volatile S admitted;

        Ticket(S target) {
            this.target = target;
        }

        boolean ready(long now) {
            return ready && now - readyAt >= 0;
        }

        boolean dispatched() {
            return admitted != null;
        }
    }
}
