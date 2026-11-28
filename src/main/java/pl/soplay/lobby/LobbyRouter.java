package pl.soplay.lobby;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Keeps selection and reservation atomic across concurrent Velocity login events. */
final class LobbyRouter<P, S> {
    private final Map<S, Load> loads = new LinkedHashMap<>();
    private final Map<P, Attempt<S>> joining = new IdentityHashMap<>();
    private final Map<P, S> connected = new IdentityHashMap<>();
    private final Predicate<P> isActive;

    LobbyRouter(List<S> servers, Predicate<P> isActive) {
        servers.forEach(server -> loads.put(server, new Load()));
        this.isActive = isActive;
    }

    synchronized S initialServer(P player) {
        return initialServer(player, server -> true);
    }

    synchronized S initialServer(P player, Predicate<S> eligible) {
        if (!isActive.test(player)) {
            return null;
        }
        var attempt = joining.get(player);
        return attempt != null ? attempt.target : reserve(player, new Attempt<>(), eligible);
    }

    synchronized Retry<S> retry(P player, S failed) {
        var attempt = joining.get(player);
        if (attempt == null || !attempt.target.equals(failed)) {
            return new Retry<>(false, null);
        }
        joining.remove(player);
        loads.get(failed).pending--;
        return new Retry<>(true, isActive.test(player) ? reserve(player, attempt, server -> true) : null);
    }

    synchronized void connected(P player, S server) {
        clear(player);
        var load = loads.get(server);
        if (load != null && isActive.test(player)) {
            connected.put(player, server);
            load.connected++;
        }
    }

    synchronized void clear(P player) {
        var attempt = joining.remove(player);
        if (attempt != null) {
            loads.get(attempt.target).pending--;
        }
        var previous = connected.remove(player);
        if (previous != null) {
            loads.get(previous).connected--;
        }
    }

    synchronized void available(S server, boolean available) {
        loads.get(server).available = available;
    }

    private S reserve(P player, Attempt<S> attempt, Predicate<S> eligible) {
        S best = null;
        int bestSize = Integer.MAX_VALUE;
        for (var entry : loads.entrySet()) {
            var load = entry.getValue();
            int size = load.connected + load.pending;
            if (load.available && size < bestSize && !attempt.tried.contains(entry.getKey())
                    && eligible.test(entry.getKey())) {
                best = entry.getKey();
                bestSize = size;
            }
        }
        if (best != null) {
            loads.get(best).pending++;
            attempt.target = best;
            attempt.tried.add(best);
            joining.put(player, attempt);
        }
        return best;
    }

    record Retry<S>(boolean handled, S next) {}

    private static final class Load {
        boolean available = true; // Try the server until the first probe provides a result.
        int connected;
        int pending;
    }

    private static final class Attempt<S> {
        final Set<S> tried = new HashSet<>();
        S target;
    }
}
