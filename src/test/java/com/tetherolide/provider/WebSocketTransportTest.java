package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import org.junit.jupiter.api.Test;

/** Bounded WebSocket transport against a minimal local server. */
class WebSocketTransportTest {

    @Test
    void rejectsAnHttpEndpointClearly() {
        try {
            WebSocketTransport.connect("http://127.0.0.1:9/stream", 1000);
            fail("An HTTP endpoint is not a WebSocket");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("ws://"), expected.getMessage());
        }
    }

    @Test
    void connectionFailureDoesNotLeakTheEndpoint() {
        try {
            WebSocketTransport.connect("ws://127.0.0.1:9/stream", 1000);
            fail("Nothing listens on the discard port");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("WebSocket"), expected.getMessage());
            assertTrue(!expected.getMessage().contains("127.0.0.1"), expected.getMessage());
        }
    }

    @Test
    void sendsAndReceivesBoundedTextMessages() throws Exception {
        LocalWebSocketServer server = new LocalWebSocketServer(false);
        try {
            WebSocketTransport transport = WebSocketTransport.connect(server.url(), 5000);
            try {
                transport.sendText("hello", 5000);
                assertEquals("hello", server.receivedText(5000));
                assertEquals("{\"choices\":[{\"delta\":{\"content\":\"Hi\"}}]}",
                    transport.nextMessage(5000));
                assertEquals("{\"choices\":[{\"finish_reason\":\"stop\"}]}",
                    transport.nextMessage(5000));
            } finally {
                transport.close();
            }
        } finally {
            server.close();
        }
    }

    @Test
    void oversizedInboundMessageIsRejected() throws Exception {
        LocalWebSocketServer server = new LocalWebSocketServer(true);
        try {
            final WebSocketTransport transport = WebSocketTransport.connect(server.url(), 5000);
            try {
                transport.sendText("hello", 5000);
                IOException failure = assertThrows(IOException.class, new NextMessage(transport));
                assertTrue(failure.getMessage().contains("exceeds"), failure.getMessage());
            } finally {
                transport.close();
            }
        } finally {
            server.close();
        }
    }

    private static final class NextMessage implements org.junit.jupiter.api.function.Executable {

        private final WebSocketTransport transport;

        NextMessage(WebSocketTransport value) {
            this.transport = value;
        }

        public void execute() throws Throwable {
            transport.nextMessage(5000);
        }
    }
}
