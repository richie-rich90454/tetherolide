package com.tetherolide.provider;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * Minimal RFC 6455 server for WebSocket tests: performs the opening handshake,
 * reads one masked client text frame and then sends scripted server frames.
 */
final class LocalWebSocketServer implements AutoCloseable {

    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private final ServerSocket serverSocket;
    private final boolean oversized;
    private final Thread thread;
    private volatile String received = "";

    LocalWebSocketServer(boolean sendOversized) throws IOException {
        this.oversized = sendOversized;
        this.serverSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        this.thread = new Thread(new ServerLoop(this));
        this.thread.setDaemon(true);
        this.thread.start();
    }

    String url() {
        return "ws://127.0.0.1:" + serverSocket.getLocalPort() + "/stream";
    }

    String httpUrl() {
        return "http://127.0.0.1:" + serverSocket.getLocalPort();
    }

    String receivedText(long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (received.length() == 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        return received;
    }

    public void close() {
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // Closing twice is harmless.
        }
    }

    private void serve() {
        try {
            Socket socket = serverSocket.accept();
            try {
                InputStream input = socket.getInputStream();
                OutputStream output = socket.getOutputStream();
                String key = handshake(input, output);
                if (key == null) {
                    return;
                }
                received = readClientText(input);
                if (oversized) {
                    StringBuilder huge = new StringBuilder();
                    for (int index = 0; index < 300 * 1024; index++) {
                        huge.append('x');
                    }
                    sendFrame(output, huge.toString());
                } else {
                    sendFrame(output, "{\"choices\":[{\"delta\":{\"content\":\"Hi\"}}]}");
                    sendFrame(output, "{\"choices\":[{\"finish_reason\":\"stop\"}]}");
                }
                Thread.sleep(300);
            } finally {
                socket.close();
            }
        } catch (Exception ignored) {
            // The test observes failures through the client side.
        }
    }

    private String handshake(InputStream input, OutputStream output) throws Exception {
        StringBuilder headers = new StringBuilder();
        while (true) {
            int current = input.read();
            if (current < 0) {
                return null;
            }
            headers.append((char) current);
            if (headers.length() >= 4
                    && headers.charAt(headers.length() - 4) == '\r'
                    && headers.charAt(headers.length() - 3) == '\n'
                    && headers.charAt(headers.length() - 2) == '\r'
                    && headers.charAt(headers.length() - 1) == '\n') {
                break;
            }
        }
        String key = "";
        String[] lines = headers.toString().split("\r\n");
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            int colon = line.indexOf(':');
            if (colon > 0 && "sec-websocket-key".equalsIgnoreCase(
                    line.substring(0, colon).trim())) {
                key = line.substring(colon + 1).trim();
            }
        }
        if (key.length() == 0) {
            return null;
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        byte[] hash = digest.digest((key + GUID).getBytes(StandardCharsets.UTF_8));
        String accept = Base64.getEncoder().encodeToString(hash);
        String response = "HTTP/1.1 101 Switching Protocols\r\n"
            + "Upgrade: websocket\r\n"
            + "Connection: Upgrade\r\n"
            + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
        output.write(response.getBytes(StandardCharsets.UTF_8));
        output.flush();
        return key;
    }

    private String readClientText(InputStream input) throws IOException {
        int first = input.read();
        int second = input.read();
        if (first < 0 || second < 0) {
            return "";
        }
        int length = second & 0x7F;
        if (length == 126) {
            length = (input.read() << 8) | input.read();
        } else if (length == 127) {
            for (int index = 0; index < 8; index++) {
                input.read();
            }
        }
        byte[] mask = new byte[4];
        readFully(input, mask);
        byte[] payload = new byte[length];
        readFully(input, payload);
        for (int index = 0; index < length; index++) {
            payload[index] = (byte) (payload[index] ^ mask[index % 4]);
        }
        return new String(payload, StandardCharsets.UTF_8);
    }

    private void sendFrame(OutputStream output, String text) throws IOException {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(0x81);
        if (payload.length < 126) {
            frame.write(payload.length);
        } else if (payload.length <= 65535) {
            frame.write(126);
            frame.write((payload.length >> 8) & 0xFF);
            frame.write(payload.length & 0xFF);
        } else {
            frame.write(127);
            long length = payload.length;
            for (int shift = 56; shift >= 0; shift -= 8) {
                frame.write((int) ((length >> shift) & 0xFF));
            }
        }
        frame.write(payload);
        output.write(frame.toByteArray());
        output.flush();
    }

    private void readFully(InputStream input, byte[] target) throws IOException {
        int offset = 0;
        while (offset < target.length) {
            int count = input.read(target, offset, target.length - offset);
            if (count < 0) {
                throw new IOException("Unexpected end of stream");
            }
            offset += count;
        }
    }

    private static final class ServerLoop implements Runnable {

        private final LocalWebSocketServer server;

        ServerLoop(LocalWebSocketServer value) {
            this.server = value;
        }

        public void run() {
            server.serve();
        }
    }
}
