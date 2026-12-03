package com.cinebook.server;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;

final class AnnouncementHub implements AutoCloseable {
    private final DatagramSocket socket;
    private final ConcurrentHashMap<InetSocketAddress,Long> listeners = new ConcurrentHashMap<>();

    AnnouncementHub(InetAddress address, int port) throws SocketException {
        socket = new DatagramSocket(new InetSocketAddress(address,port));
    }

    int port() { return socket.getLocalPort(); }

    void subscribe(InetAddress address,int port) {
        purge();
        if (listeners.size()<512) listeners.put(new InetSocketAddress(address,port),System.currentTimeMillis()+90_000);
    }

    void publish(String message) {
        purge();
        byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        for (var destination : listeners.keySet()) {
            try { socket.send(new DatagramPacket(bytes,bytes.length,destination)); }
            catch (IOException ignored) { /* UDP is an optional notification channel. */ }
        }
    }

    private void purge() { listeners.values().removeIf(expires -> expires <= System.currentTimeMillis()); }

    @Override public void close() { socket.close(); }
}
