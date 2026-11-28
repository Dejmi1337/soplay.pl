package pl.soplay.network;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TransferChannelTest {
    @Test
    void decodesOnlyBoundedServerNames() {
        assertEquals("mini-games_1", TransferChannel.read("mini-games_1".getBytes(StandardCharsets.UTF_8)));
        assertNull(TransferChannel.read(new byte[0]));
        assertNull(TransferChannel.read(new byte[65]));
        assertNull(TransferChannel.read("queue\nsurvival".getBytes(StandardCharsets.UTF_8)));
        assertNull(TransferChannel.read("łobby".getBytes(StandardCharsets.UTF_8)));
    }
}
