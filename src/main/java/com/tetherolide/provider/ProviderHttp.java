package com.tetherolide.provider;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.platform.RuntimeProfile;
import com.tetherolide.platform.TaskExecutor;
import com.tetherolide.platform.VirtualThreadExecutor;
import com.tetherolide.provider.auth.AuthHeader;
import com.tetherolide.provider.auth.AwsSignatureV4;
import com.tetherolide.security.CredentialStore;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Shared HTTP client, worker pool and request helpers for protocol adapters. */
final class ProviderHttp {

    static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private static final int VIRTUAL_LIMIT = 64;

    // A bounded queue stops repeated requests from accumulating unbounded work.
    // When the runtime offers virtual threads the same bound applies through a
    // semaphore, so a long streaming inference cannot starve discovery calls.
    private static final ExecutorService EXECUTOR = createExecutor();

    private ProviderHttp() {
    }

    static ExecutorService executor() {
        return EXECUTOR;
    }

    private static ExecutorService createExecutor() {
        if (RuntimeProfile.detect().virtualThreadsEnabled()) {
            return new TaskExecutorService(
                    new VirtualThreadExecutor("provider-executor", VIRTUAL_LIMIT));
        }
        return new ThreadPoolExecutor(8, 8, 0L,
                TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(16),
                new ProviderThreadFactory(), new ThreadPoolExecutor.AbortPolicy());
    }

    static String base(InferenceRequest request, ProviderDescriptor descriptor,
                       ProviderAccount account) throws IOException {
        String base = "";
        if (request != null && request.getBaseUrl() != null) {
            base = request.getBaseUrl();
        }
        if (base.length() == 0 && account != null && account.getEndpoint() != null) {
            base = account.getEndpoint();
        }
        if (base.length() == 0 && descriptor != null && descriptor.getBaseUrl() != null) {
            base = descriptor.getBaseUrl();
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.length() == 0) {
            throw new IOException("Provider endpoint is not configured");
        }
        return base;
    }

    static String url(String base, String path) throws IOException {
        String normalized = base;
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        String suffix = path == null ? "" : path;
        if (suffix.length() > 0 && !suffix.startsWith("/")) {
            suffix = "/" + suffix;
        }
        String target = normalized + suffix;
        try {
            URI.create(target);
        } catch (IllegalArgumentException error) {
            throw new IOException("Invalid provider URL", error);
        }
        return target;
    }

    /** Builds a normalized error from the status code alone; bodies can echo credentials. */
    static ProviderFailure httpError(int statusCode) {
        if (statusCode == 402) {
            // Vendor quota shape (payment required); fromStatus alone leaves it UNKNOWN.
            return new ProviderFailure(ProviderErrorKind.RATE_LIMIT, statusCode);
        }
        return new ProviderFailure(ProviderErrorKind.fromStatus(statusCode), statusCode);
    }

    static long now() {
        return System.currentTimeMillis();
    }

    static HttpResponse<InputStream> send(HttpRequest request) throws IOException {
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException interrupted) {
            // Restoring the interrupt flag lets cancellation propagate to the worker.
            Thread.currentThread().interrupt();
            throw new IOException("Provider request interrupted", interrupted);
        }
    }

    static String secret(CredentialStore store, ProviderAccount account) throws IOException {
        return secret(store, account, null);
    }

    /**
     * Reads the credential reference mapped by the header, falling back to the
     * account's own reference. The secret is never placed in a URL.
     */
    static String secret(CredentialStore store, ProviderAccount account, AuthHeader header)
            throws IOException {
        String reference = "";
        if (header != null && header.getCredentialRef().length() > 0) {
            reference = header.getCredentialRef();
        } else if (account != null && account.getCredentialRef() != null) {
            reference = account.getCredentialRef();
        }
        if (reference.length() == 0) {
            return "";
        }
        return store.read(reference);
    }

    static HttpRequest.Builder authorized(String target, String secret, String headerName) {
        return authorized(target, secret, AuthHeader.of(headerName));
    }

    /** Applies an allow-listed authentication header to the request. */
    static HttpRequest.Builder authorized(String target, String secret, AuthHeader header) {
        if (header == null) {
            throw new IllegalArgumentException("Authentication header is required");
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(target))
                .timeout(Duration.ofSeconds(180));
        if (secret != null && secret.length() > 0) {
            builder.header(header.getName(), header.value(secret));
        }
        return builder;
    }

    /**
     * Builds a request signed with AWS Signature Version 4. The signer is
     * applied to the real request path, so the Authorization, x-amz-date and
     * x-amz-content-sha256 headers are part of every signed call.
     */
    static HttpRequest.Builder awsSigned(String target, String method, byte[] payload,
            Map<String, String> headers, AwsSignatureV4 signer) {
        if (signer == null) {
            throw new IllegalArgumentException("AWS signer is required");
        }
        Map<String, String> signed = signer.sign(method, target, headers, payload, now());
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(target))
                .timeout(Duration.ofSeconds(180));
        for (Map.Entry<String, String> entry : signed.entrySet()) {
            builder.header(entry.getKey(), entry.getValue());
        }
        return builder;
    }

    /** Reads a profile-declared authentication header, if any. */
    static AuthHeader authHeader(String metadataJson, String fallbackName) {
        return AuthHeader.fromMetadata(metadataJson, fallbackName);
    }

    static String limitedText(InputStream stream, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        while (true) {
            int count = stream.read(chunk);
            if (count < 0) {
                break;
            }
            if (output.size() + count > maxBytes) {
                throw new IOException("Response body exceeds " + maxBytes + " bytes");
            }
            output.write(chunk, 0, count);
        }
        return new String(output.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    static String metadataField(String metadataJson, String name) {
        if (metadataJson == null || metadataJson.length() == 0) {
            return "";
        }
        try {
            String value = Json.field(metadataJson, name);
            return value == null ? "" : value;
        } catch (IOException malformedMetadata) {
            return "";
        }
    }

    /** Adapts a bounded {@link TaskExecutor} to the ExecutorService API providers use. */
    static final class TaskExecutorService extends AbstractExecutorService {

        private final TaskExecutor delegate;
        private volatile boolean shutdown;

        TaskExecutorService(TaskExecutor value) {
            this.delegate = value;
        }

        public void execute(Runnable command) {
            if (command == null) {
                throw new NullPointerException("task is required");
            }
            if (this.shutdown) {
                throw new RejectedExecutionException("provider executor is shut down");
            }
            this.delegate.submit(command);
        }

        public void shutdown() {
            this.shutdown = true;
            this.delegate.shutdown();
        }

        public List<Runnable> shutdownNow() {
            shutdown();
            return new ArrayList<Runnable>();
        }

        public boolean isShutdown() {
            return this.shutdown;
        }

        public boolean isTerminated() {
            return this.shutdown && this.delegate.activeCount() == 0;
        }

        public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            long deadline = System.nanoTime() + unit.toNanos(timeout);
            while (!isTerminated()) {
                if (System.nanoTime() >= deadline) {
                    return false;
                }
                Thread.sleep(10L);
            }
            return true;
        }
    }
}
