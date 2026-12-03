package com.cinebook.common;

import java.io.*;
import java.net.*;
import static com.cinebook.common.Protocol.*;

public final class TcpClient implements AutoCloseable {
    private final String host;
    private final int port;
    private Socket socket;
    private DataInputStream input;
    private DataOutputStream output;

    public TcpClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public synchronized Response send(Request request) throws IOException {
        try {
            if (socket == null) {
                socket = new Socket();
                socket.connect(new InetSocketAddress(host, port), 4_000);
                socket.setSoTimeout(8_000);
                input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            }
            write(output, request);
            Response response = read(input, Response.class);
            if (!request.id().equals(response.id())) throw new IOException("Response ID mismatch");
            return response;
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    @Override public synchronized void close() {
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) {}
            socket = null;
        }
    }
}
