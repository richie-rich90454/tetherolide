package com.tetherolide.harness;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Bounded and redacted JSON-RPC reads from an untrusted harness process. */
public final class JsonRpcTransportHardeningTest {

    @Test
    public void credentialBearingAgentErrorIsRedacted() throws Exception {
        JsonRpcTransport transport = new JsonRpcTransport(executable(), arguments("secret"), null);
        transport.connect();
        try {
            transport.request("ping", "{}", 3);
            fail("Expected the agent error to fail the request");
        } catch (IOException expected) {
            assertFalse(expected.getMessage().contains("secret-value"), expected.getMessage());
            assertTrue(expected.getMessage().contains("Harness error"), expected.getMessage());
        } finally {
            transport.close();
        }
    }

    @Test
    public void oversizedAgentLineIsNotBuffered() throws Exception {
        JsonRpcTransport transport = new JsonRpcTransport(executable(), arguments("large"), null);
        transport.connect();
        try {
            transport.request("ping", "{}", 2);
            fail("Expected an oversized response to fail the request");
        } catch (IOException expected) {
            assertFalse(expected.getMessage().contains("xxxx"), expected.getMessage());
        } finally {
            transport.close();
        }
    }

    private static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String arguments(String mode) {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.SecretErrorJsonRpcAgent " + mode;
    }
}
