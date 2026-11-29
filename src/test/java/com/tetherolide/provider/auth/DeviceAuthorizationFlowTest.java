package com.tetherolide.provider.auth;

import java.io.IOException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Device authorization request, bounded polling, expiry and explicit cancellation. */
public final class DeviceAuthorizationFlowTest {

    private static final String DEVICE_JSON = "{\"device_code\":\"device-secret\","
            + "\"user_code\":\"ABCD-1234\",\"verification_uri\":\"https://example.test/activate\","
            + "\"expires_in\":60,\"interval\":1}";
    private static final String PENDING_JSON =
            "{\"error\":\"authorization_pending\",\"error_description\":\"wait-secret\"}";
    private static final String TOKEN_JSON = "{\"access_token\":\"device-access-secret\","
            + "\"refresh_token\":\"device-refresh-secret\",\"token_type\":\"Bearer\","
            + "\"expires_in\":1800}";

    @Test
    public void requestPostsOfficialParameters() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.deviceJson = DEVICE_JSON;
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setDeviceAuthorizationUrl(server.baseUrl() + "/device");
            config.setClientId("client-1");
            config.setScopes("read write");
            DeviceAuthorization authorization = new DeviceAuthorizationFlow(config).request();
            Assertions.assertEquals("device-secret", authorization.getDeviceCode());
            Assertions.assertEquals("ABCD-1234", authorization.getUserCode());
            Assertions.assertEquals("https://example.test/activate",
                    authorization.getVerificationUri());
            Assertions.assertEquals(60L, authorization.getExpiresIn());
            Assertions.assertEquals(1L, authorization.getInterval());
            Assertions.assertEquals("POST", handler.method);
            Assertions.assertEquals("client-1", AuthTestSupport.value(handler.body, "client_id"));
            Assertions.assertEquals("read write", AuthTestSupport.value(handler.body, "scope"));
            Assertions.assertFalse(authorization.toString().contains("device-secret"));
        } finally {
            server.close();
        }
    }

    @Test
    public void pollWaitsThroughPendingThenReturnsToken() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.deviceJson = DEVICE_JSON;
        handler.sequence = new String[] {PENDING_JSON, TOKEN_JSON};
        handler.sequenceStatus = new int[] {400, 200};
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setDeviceAuthorizationUrl(server.baseUrl() + "/device");
            config.setTokenUrl(server.baseUrl() + "/token");
            DeviceAuthorizationFlow flow = new DeviceAuthorizationFlow(config);
            DeviceAuthorization authorization = flow.request();
            TokenResponse response = flow.poll(authorization);
            Assertions.assertEquals("device-access-secret", response.getAccessToken());
            Assertions.assertEquals(2, handler.tokenCalls);
            Assertions.assertEquals("urn:ietf:params:oauth:grant-type:device_code",
                    AuthTestSupport.value(handler.body, "grant_type"));
            Assertions.assertEquals("device-secret",
                    AuthTestSupport.value(handler.body, "device_code"));
        } finally {
            server.close();
        }
    }

    @Test
    public void slowDownAndExplicitCancellationStopPolling()
            throws IOException, InterruptedException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.deviceJson = DEVICE_JSON;
        handler.sequence = new String[] {PENDING_JSON,
                "{\"error\":\"slow_down\"}", TOKEN_JSON};
        handler.sequenceStatus = new int[] {400, 400, 200};
        AuthFixtureServer server = new AuthFixtureServer(handler);
        DeviceAuthorizationFlow flow;
        Thread canceller;
        try {
            OAuthConfig config = new OAuthConfig();
            config.setDeviceAuthorizationUrl(server.baseUrl() + "/device");
            config.setTokenUrl(server.baseUrl() + "/token");
            flow = new DeviceAuthorizationFlow(config);
            DeviceAuthorization authorization = flow.request();
            CancelWhenPolledTwice task = new CancelWhenPolledTwice(handler, flow);
            canceller = new Thread(task, "oauth-cancel-test");
            canceller.start();
            try {
                flow.poll(authorization);
                Assertions.fail("Expected polling to stop after cancellation");
            } catch (IOException canceled) {
                Assertions.assertTrue(canceled.getMessage().contains("canceled"));
                Assertions.assertFalse(canceled.getMessage().contains("wait-secret"));
            } finally {
                task.halt();
                canceller.interrupt();
                canceller.join(2000L);
            }
            Assertions.assertEquals(2, handler.tokenCalls);
            Assertions.assertTrue(flow.isCanceled());
        } finally {
            server.close();
        }
    }

    @Test
    public void pollingStopsAtExpiry() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.deviceJson = "{\"device_code\":\"device-secret\",\"user_code\":\"ABCD-1234\","
                + "\"verification_uri\":\"https://example.test/activate\","
                + "\"expires_in\":1,\"interval\":1}";
        handler.responseBody = PENDING_JSON;
        handler.status = 400;
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setDeviceAuthorizationUrl(server.baseUrl() + "/device");
            config.setTokenUrl(server.baseUrl() + "/token");
            DeviceAuthorizationFlow flow = new DeviceAuthorizationFlow(config);
            DeviceAuthorization authorization = flow.request();
            try {
                flow.poll(authorization);
                Assertions.fail("Expected polling to stop at the deadline");
            } catch (IOException expired) {
                Assertions.assertTrue(expired.getMessage().contains("expired"));
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void cancellationBeforePollingStopsImmediately() {
        DeviceAuthorizationFlow flow = new DeviceAuthorizationFlow(new OAuthConfig());
        flow.cancel();
        DeviceAuthorization authorization =
                new DeviceAuthorization("device-secret", "ABCD-1234", "https://example.test", 60, 1);
        try {
            flow.poll(authorization);
            Assertions.fail("Expected a canceled flow to stop before any request");
        } catch (IOException canceled) {
            Assertions.assertTrue(canceled.getMessage().contains("canceled"));
        }
    }

    private static final class CancelWhenPolledTwice implements Runnable {

        private final OAuthFixtureHandler handler;
        private final DeviceAuthorizationFlow flow;
        private volatile boolean halted;

        CancelWhenPolledTwice(OAuthFixtureHandler handler, DeviceAuthorizationFlow flow) {
            this.handler = handler;
            this.flow = flow;
        }

        public void run() {
            long started = System.currentTimeMillis();
            while (!halted && System.currentTimeMillis() - started < 5000L) {
                if (handler.tokenCalls >= 2) {
                    flow.cancel();
                    return;
                }
                try {
                    Thread.sleep(20L);
                } catch (InterruptedException interrupted) {
                    // Leaving the loop on interrupt keeps the test thread from lingering.
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        void halt() {
            this.halted = true;
        }
    }
}
