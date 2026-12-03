package com.cinebook.common;

import java.io.*;
import java.util.UUID;

public final class Protocol {
    private Protocol() {}
    public static final int LIMIT = 256 * 1024;
    public enum Operation {
        REGISTER, LOGIN, LOGOUT, PROFILE, UPDATE_PROFILE, CHANGE_PASSWORD,
        MOVIES, CINEMAS, ROOMS, SCREENINGS, SEATS, HOLD, RELEASE, PAY, CANCEL,
        RESERVATIONS, TICKETS, VERIFY, STATS, ANALYTICS, SAVE_MOVIE, ARCHIVE_MOVIE,
        SAVE_CINEMA, ADD_ROOM, UPDATE_ROOM, SAVE_SCREENING, CANCEL_SCREENING, CUSTOMERS,
        SET_ACTIVE, ANNOUNCE, UDP_SUBSCRIBE, QUOTE
    }

    public record Request(String id, Operation operation, String token,
                          String[] args, long timestamp) implements Serializable {
        public static Request create(Operation operation, String token, String... args) {
            return new Request(UUID.randomUUID().toString(), operation, token, args, System.currentTimeMillis());
        }
    }

    public record Response(String id, boolean success, String code, String message,
                           String[][] rows) implements Serializable {
        public static Response ok(Request request, String[]... rows) {
            return new Response(request.id(), true, "OK", "", rows);
        }
        public static Response error(Request request, String code, String message) {
            return new Response(request.id(), false, code, message, new String[0][]);
        }
    }

    public static void write(DataOutputStream output, Serializable value) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (var objects = new ObjectOutputStream(buffer)) { objects.writeObject(value); }
        if (buffer.size() > LIMIT) throw new IOException("Protocol frame too large");
        output.writeInt(buffer.size());
        buffer.writeTo(output);
        output.flush();
    }

    public static <T> T read(DataInputStream input, Class<T> type) throws IOException {
        int length = input.readInt();
        if (length < 1 || length > LIMIT) throw new IOException("Invalid protocol frame size");
        byte[] frame = new byte[length];
        input.readFully(frame);
        try (var objects = new ObjectInputStream(new ByteArrayInputStream(frame))) {
            objects.setObjectInputFilter(info -> {
                if (info.depth() > 8 || info.references() > 30_000 || info.arrayLength() > 4_000)
                    return ObjectInputFilter.Status.REJECTED;
                Class<?> clazz = info.serialClass();
                if (clazz == null) return ObjectInputFilter.Status.UNDECIDED;
                return clazz == type || clazz == String.class || clazz == String[].class
                    || clazz == String[][].class || clazz == Operation.class || clazz == Enum.class
                    ? ObjectInputFilter.Status.ALLOWED : ObjectInputFilter.Status.REJECTED;
            });
            Object value = objects.readObject();
            if (!type.isInstance(value)) throw new IOException("Unexpected protocol object");
            return type.cast(value);
        } catch (ClassNotFoundException e) { throw new IOException("Unknown protocol type", e); }
    }
}
