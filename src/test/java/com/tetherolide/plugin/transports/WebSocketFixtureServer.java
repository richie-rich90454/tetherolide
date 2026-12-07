package com.tetherolide.plugin.transports;

import com.tetherolide.plugin.PluginJson;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;

/** Minimal RFC 6455 loopback server that answers one plugin JSON-RPC request. */
final class WebSocketFixtureServer {

    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_FRAME_BYTES = 1024 * 1024;

    private final ServerSocket server;
    private final Thread worker;

    final CountDownLatch received = new CountDownLatch(1);
    volatile String lastRequest = "";
    volatile String authorization = "";
    volatile boolean silent;
    volatile boolean oversized;

    WebSocketFixtureServer() throws IOException {
        server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        worker = new Thread(new ConnectionRunner(this), "tetherolide-plugin-ws-fixture");
        worker.setDaemon(true);
        worker.start();
    }

    String baseUrl() {
        return "ws://127.0.0.1:" + server.getLocalPort() + "/plugin";
    }

    void stop() {
        try {
            server.close();
        } catch (IOException error) {
            // why: the fixture is already gone, so there is nothing to release
        }
        worker.interrupt();
    }

    void handle(Socket socket) {
        try {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();
            if (!handshake(socket, input, output)) {
                return;
            }
            while (true) {
                Frame frame = readFrame(input);
                if (frame == null) {
                    break;
                }
                if (frame.opcode == 8) {
                    sendFrame(output, 8, new byte[0]);
                    break;
                }
                if (frame.opcode == 9) {
                    sendFrame(output, 10, frame.payload);
                    continue;
                }
                if (frame.opcode != 1) {
                    continue;
                }
                respond(output, new String(frame.payload, StandardCharsets.UTF_8));
            }
            socket.close();
        } catch (IOException error) {
            // why: the fixture ends quietly when the client disconnects first
        }
    }

    private boolean handshake(Socket socket, InputStream input, OutputStream output)
            throws IOException {
        String requestHeaders = readHeaders(input);
        String key = header(requestHeaders, "sec-websocket-key");
        authorization = header(requestHeaders, "authorization");
        if (key.length() == 0) {
            socket.close();
            return false;
        }
        String headers = "HTTP/1.1 101 Switching Protocols\r\n"
            + "Upgrade: websocket\r\n"
            + "Connection: Upgrade\r\n"
            + "Sec-WebSocket-Accept: " + accept(key) + "\r\n\r\n";
        output.write(headers.getBytes(StandardCharsets.US_ASCII));
        output.flush();
        return true;
    }

    private Frame readFrame(InputStream input) throws IOException {
        int first = input.read();
        if (first < 0) {
            return null;
        }
        int second = input.read();
        if (second < 0) {
            return null;
        }
        boolean masked = (second & 0x80) != 0;
        long length = second & 0x7fL;
        if (length == 126L) {
            length = readUnsignedShort(input);
        } else if (length == 127L) {
            length = readLong(input);
        }
        if (length > MAX_FRAME_BYTES) {
            return null;
        }
        byte[] mask = new byte[4];
        if (masked) {
            readFully(input, mask, mask.length);
        }
        byte[] payload = new byte[(int) length];
        readFully(input, payload, payload.length);
        if (masked) {
            for (int index = 0; index < payload.length; index++) {
                payload[index] = (byte) (payload[index] ^ mask[index % 4]);
            }
        }
        Frame frame = new Frame();
        frame.opcode = first & 0x0f;
        frame.payload = payload;
        return frame;
    }

    private void respond(OutputStream output, String text) throws IOException {
        lastRequest = text;
        received.countDown();
        if (oversized) {
            StringBuilder large = new StringBuilder();
            for (int index = 0; index < 300 * 1024; index++) {
                large.append('x');
            }
            sendFrame(output, 1, large.toString().getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (silent) {
            return;
        }
        String id = PluginJson.field(text, "id");
        String method = PluginJson.field(text, "method");
        if (id.length() > 0) {
            String reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":{\"method\":" + PluginJson.quote(method) + "}}";
            sendFrame(output, 1, reply.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final class Frame {

        int opcode;
        byte[] payload;
    }

    private static String readHeaders(InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int value = input.read();
        while (value != -1 && buffer.size() < 8192) {
            buffer.write(value);
            if (endsWithHeaders(buffer.toByteArray())) {
                break;
            }
            value = input.read();
        }
        return new String(buffer.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static String header(String headers, String name) {
        String[] lines = headers.split("\r\n");
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            if (line.toLowerCase().startsWith(name + ":")) {
                return line.substring(line.indexOf(':') + 1).trim();
            }
        }
        return "";
    }

    private static boolean endsWithHeaders(byte[] bytes) {
        int size = bytes.length;
        if (size < 4) {
            return false;
        }
        return bytes[size - 1] == '\n' && bytes[size - 2] == '\r'
            && bytes[size - 3] == '\n' && bytes[size - 4] == '\r';
    }

    private static String accept(String key) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] bytes = digest.digest((key + GUID).getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(bytes);
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("SHA-1 is unavailable", error);
        }
    }

    private static void sendFrame(OutputStream output, int opcode, byte[] payload)
            throws IOException {
        int length = payload.length;
        output.write(0x80 | opcode);
        if (length < 126) {
            output.write(length);
        } else if (length <= 0xffff) {
            output.write(126);
            output.write((length >>> 8) & 0xff);
            output.write(length & 0xff);
        } else {
            output.write(127);
            for (int shift = 56; shift >= 0; shift -= 8) {
                output.write((int) (((long) length >>> shift) & 0xffL));
            }
        }
        output.write(payload);
        output.flush();
    }

    private static void readFully(InputStream input, byte[] target, int count) throws IOException {
        int offset = 0;
        while (offset < count) {
            int read = input.read(target, offset, count - offset);
            if (read < 0) {
                throw new IOException("WebSocket fixture connection closed");
            }
            offset += read;
        }
    }

    private static int readUnsignedShort(InputStream input) throws IOException {
        byte[] bytes = new byte[2];
        readFully(input, bytes, bytes.length);
        return ((bytes[0] & 0xff) << 8) | (bytes[1] & 0xff);
    }

    private static long readLong(InputStream input) throws IOException {
        byte[] bytes = new byte[8];
        readFully(input, bytes, bytes.length);
        long value = 0L;
        for (int index = 0; index < bytes.length; index++) {
            value = (value << 8) | (bytes[index] & 0xffL);
        }
        return value;
    }

    /** Named runnable that accepts one connection and runs the handshake loop. */
    private static final class ConnectionRunner implements Runnable {

        private final WebSocketFixtureServer owner;

        ConnectionRunner(WebSocketFixtureServer serverValue) {
            this.owner = serverValue;
        }

        public void run() {
            try {
                Socket socket = owner.server.accept();
                owner.handle(socket);
            } catch (IOException error) {
                // why: closing the fixture unblocks accept and ends the thread
            }
        }
    }
}
