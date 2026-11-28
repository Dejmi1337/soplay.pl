package pl.soplay.network;

import java.nio.charset.StandardCharsets;

public final class TransferChannel {
    public static final String ID = "soplay:transfer";
    private static final int MAX_LENGTH = 64;

    private TransferChannel() {}

    public static boolean valid(String name) {
        if (name.length() < 1 || name.length() > MAX_LENGTH) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-' || c == '_')) {
                return false;
            }
        }
        return true;
    }

    public static String read(byte[] data) {
        if (data.length < 1 || data.length > MAX_LENGTH) {
            return null;
        }
        String name = new String(data, StandardCharsets.US_ASCII);
        return valid(name) ? name : null;
    }
}
