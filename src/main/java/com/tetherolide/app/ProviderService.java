package com.tetherolide.app;

import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.Json;
import com.tetherolide.provider.ModelFactory;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.ProviderHealth;
import com.tetherolide.provider.ProviderHealthCheck;
import com.tetherolide.provider.ProviderErrorKind;
import com.tetherolide.provider.ProviderFailure;
import com.tetherolide.provider.ProviderProfiles;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.provider.auth.AuthState;
import com.tetherolide.provider.auth.OAuthConfig;
import com.tetherolide.provider.auth.OAuthException;
import com.tetherolide.provider.auth.OAuthSession;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.storage.AccountRepository;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Accounts, discovery, routing and transparent fallback policy. */
public class ProviderService {

    private final AccountRepository accounts;
    private final CredentialStore credentials;
    private final Map<String, ProviderDescriptor> profiles =
        new HashMap<String, ProviderDescriptor>();
    private final Map<String, ProviderAdapter> adapters =
        new HashMap<String, ProviderAdapter>();
    private final Map<String, OAuthSession> oauthSessions =
        new HashMap<String, OAuthSession>();
    private final Map<String, AuthState> authStates =
        new java.util.concurrent.ConcurrentHashMap<String, AuthState>();
    private final Map<String, ProviderHealth> accountHealth =
        new java.util.concurrent.ConcurrentHashMap<String, ProviderHealth>();
    private boolean fallbackEnabled;
    private String lastRoutingNote;

    public ProviderService(AccountRepository accountRepository,
                           CredentialStore credentialStore) {
        this.accounts = accountRepository;
        this.credentials = credentialStore;
        List<ProviderDescriptor> loaded;
        try {
            loaded = ProviderProfiles.load();
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Provider profiles could not be loaded", error);
        }
        for (int index = 0; index < loaded.size(); index++) {
            ProviderDescriptor descriptor = loaded.get(index);
            profiles.put(descriptor.getId(), descriptor);
        }
    }

    public List<ProviderDescriptor> profiles() {
        ArrayList<ProviderDescriptor> result = new ArrayList<ProviderDescriptor>();
        result.addAll(profiles.values());
        return result;
    }

    public void setFallbackEnabled(boolean value) {
        this.fallbackEnabled = value;
    }

    public boolean isFallbackEnabled() {
        return fallbackEnabled;
    }

    public String getLastRoutingNote() {
        return lastRoutingNote;
    }

    /** Records the most recent health observation for one account. */
    public void recordHealth(UUID accountId, ProviderHealth health) {
        if (accountId == null || health == null) {
            return;
        }
        accountHealth.put(accountId.toString(), health);
    }

    /** Returns the last recorded health, or an unknown state when never checked. */
    public ProviderHealth lastHealth(UUID accountId) {
        if (accountId == null) {
            return ProviderHealth.unknown("No account selected", 0);
        }
        ProviderHealth health = accountHealth.get(accountId.toString());
        if (health == null) {
            return ProviderHealth.unknown("Not checked yet", 0);
        }
        return health;
    }

    /** Probes one account, records the result and returns it. */
    public ProviderHealth checkHealth(UUID accountId) throws Exception {
        ProviderAccount account = accounts.find(accountId);
        if (account == null) {
            throw new java.io.IOException("Account was not found");
        }
        ProviderAdapter adapter = adapter(account);
        ProviderHealth health;
        if (adapter instanceof ProviderHealthCheck) {
            health = ((ProviderHealthCheck) adapter).health(account)
                .toCompletableFuture().get(30, TimeUnit.SECONDS);
        } else {
            health = ProviderHealth.unknown("Adapter does not support health checks",
                System.currentTimeMillis());
        }
        recordHealth(accountId, health);
        if (health.isHealthy()) {
            recordRequestSuccess(accountId);
        } else {
            recordRequestFailure(accountId,
                ProviderErrorKind.fromCode(health.getMessage()).name(), null);
        }
        return health;
    }

    /** Re-reads one account so callers see the freshly persisted state. */
    public ProviderAccount refreshAccountState(UUID accountId) {
        if (accountId == null) {
            return null;
        }
        return accounts.find(accountId);
    }

    /** Records a successful request: clears the last error and stamps the time. */
    public void recordRequestSuccess(UUID accountId) {
        ProviderAccount account = accounts.find(accountId);
        if (account == null) {
            return;
        }
        long now = System.currentTimeMillis();
        account.setLastSuccessAt(now);
        account.setLastErrorKind("");
        account.setLastErrorAt(0L);
        account.setUpdatedAt(now);
        accounts.save(account);
    }

    /** Records a normalized failure kind; an optional quota note is kept verbatim. */
    public void recordRequestFailure(UUID accountId, String errorKind, String quotaNote) {
        ProviderAccount account = accounts.find(accountId);
        if (account == null) {
            return;
        }
        long now = System.currentTimeMillis();
        account.setLastErrorKind(normalizeKind(errorKind));
        account.setLastErrorAt(now);
        if (quotaNote != null) {
            account.setQuotaNote(quotaNote);
        }
        account.setUpdatedAt(now);
        accounts.save(account);
    }

    /** Records the auth refresh lifecycle without ever storing token material. */
    public void recordAuthLifecycle(UUID accountId, boolean success, String errorKind) {
        ProviderAccount account = accounts.find(accountId);
        if (account == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (success) {
            account.setAuthRefreshAt(now);
            account.setAuthErrorKind("");
            account.setAuthErrorAt(0L);
        } else {
            account.setAuthErrorKind(normalizeKind(errorKind));
            account.setAuthErrorAt(now);
        }
        account.setUpdatedAt(now);
        accounts.save(account);
    }

    /** Clears every recorded runtime value for one account. */
    public void resetAccountState(UUID accountId) {
        ProviderAccount account = accounts.find(accountId);
        if (account == null) {
            return;
        }
        long now = System.currentTimeMillis();
        account.clearRuntimeState();
        account.setUpdatedAt(now);
        accounts.save(account);
    }

    private static String normalizeKind(String errorKind) {
        if (errorKind == null || errorKind.length() == 0) {
            return ProviderErrorKind.UNKNOWN.name();
        }
        return errorKind;
    }

    private static String errorKindOf(Exception error) {
        if (error instanceof ProviderFailure) {
            return ((ProviderFailure) error).getKind().name();
        }
        if (error instanceof java.net.ConnectException
                || error instanceof java.net.UnknownHostException
                || error instanceof java.net.http.HttpTimeoutException
                || error instanceof java.util.concurrent.TimeoutException) {
            return ProviderErrorKind.UNAVAILABLE.name();
        }
        return ProviderErrorKind.UNKNOWN.name();
    }

    public ProviderAccount addAccount(String providerId, String name, String endpoint,
                                      String apiKey) throws Exception {
        ProviderDescriptor descriptor = profiles.get(providerId);
        if (descriptor == null) {
            descriptor = new ProviderDescriptor();
            descriptor.setId(providerId);
            descriptor.setDisplayName(providerId);
            descriptor.setProtocol("openai-compatible");
            descriptor.setBuiltIn(false);
            profiles.put(providerId, descriptor);
        }
        ProviderAccount account = new ProviderAccount();
        account.setProviderId(providerId);
        account.setDisplayName(name == null || name.length() == 0 ? providerId : name);
        account.setEndpoint(endpoint == null || endpoint.length() == 0
            ? descriptor.getBaseUrl() : endpoint);
        account.setAuthType(descriptor.getAuthType());
        account.setCredentialRef("credential-" + Ids.text(account.getId()));
        credentials.store(account.getCredentialRef(), apiKey == null ? "" : apiKey);
        try {
            accounts.save(account);
        } catch (RuntimeException error) {
            // The account row is the owner of the credential reference; do not orphan it.
            try {
                credentials.delete(account.getCredentialRef());
            } catch (java.io.IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
        return account;
    }

    public ProviderAccount addOAuthAccount(String providerId, String name, String endpoint,
            String authType, OAuthConfig config) throws Exception {
        if (!"oauth-authorization-code-pkce".equals(authType)
                && !"device-code".equals(authType)) {
            throw new java.io.IOException("Unsupported OAuth authentication type");
        }
        ProviderDescriptor descriptor = profiles.get(providerId);
        if (descriptor == null) {
            descriptor = new ProviderDescriptor();
            descriptor.setId(providerId);
            descriptor.setDisplayName(providerId);
            descriptor.setProtocol("openai-compatible");
            descriptor.setBuiltIn(false);
            profiles.put(providerId, descriptor);
        }
        ProviderAccount account = new ProviderAccount();
        account.setProviderId(providerId);
        account.setDisplayName(name == null || name.length() == 0 ? providerId : name);
        account.setEndpoint(endpoint == null || endpoint.length() == 0
            ? descriptor.getBaseUrl() : endpoint);
        account.setAuthType(authType);
        String idText = Ids.text(account.getId());
        String accessRef = "oauth-access-" + idText;
        String refreshRef = "oauth-refresh-" + idText;
        account.setCredentialRef(accessRef);
        // Only the references are persisted; tokens never enter an ordinary record.
        account.setMetadataJson(oauthMetadata(config, accessRef, refreshRef));
        OAuthSession session = new OAuthSession(credentials, accessRef, refreshRef);
        oauthSessions.put(idText, session);
        accounts.save(account);
        return account;
    }

    public OAuthConfig oauthConfig(UUID id) throws Exception {
        ProviderAccount account = accounts.find(id);
        if (account == null) {
            throw new java.io.IOException("Account was not found");
        }
        String oauthJson = Json.field(account.getMetadataJson(), "oauth");
        if (oauthJson.length() == 0) {
            throw new java.io.IOException("Account has no OAuth configuration");
        }
        Map<String, String> fields = Json.object(oauthJson);
        OAuthConfig config = new OAuthConfig();
        config.setAuthorizeUrl(fields.get("authorizeUrl"));
        config.setTokenUrl(fields.get("tokenUrl"));
        config.setDeviceAuthorizationUrl(fields.get("deviceAuthorizationUrl"));
        config.setClientId(fields.get("clientId"));
        config.setRedirectUri(fields.get("redirectUri"));
        config.setScopes(fields.get("scopes"));
        config.setUsePkce(Json.bool(fields.get("usePkce")));
        config.setProtocolName(fields.get("protocolName"));
        config.setProtocolVersion(fields.get("protocolVersion"));
        return config;
    }

    public OAuthSession oauthSession(UUID id) throws Exception {
        String idText = Ids.text(id);
        OAuthSession cached = oauthSessions.get(idText);
        if (cached != null) {
            return cached;
        }
        ProviderAccount account = accounts.find(id);
        if (account == null) {
            throw new java.io.IOException("Account was not found");
        }
        String accessRef = Json.field(account.getMetadataJson(), "accessRef");
        String refreshRef = Json.field(account.getMetadataJson(), "refreshRef");
        if (accessRef.length() == 0) {
            throw new java.io.IOException("Account has no OAuth credential references");
        }
        // Rebuilding from metadata keeps sign-in available after a restart.
        OAuthSession session = new OAuthSession(credentials, accessRef, refreshRef);
        oauthSessions.put(idText, session);
        return session;
    }

    private String oauthMetadata(OAuthConfig config, String accessRef, String refreshRef) {
        Map<String, String> fields = new HashMap<String, String>();
        fields.put("oauth", oauthJson(config));
        fields.put("accessRef", accessRef);
        fields.put("refreshRef", refreshRef);
        return Json.stringify(fields);
    }

    private String oauthJson(OAuthConfig config) {
        Map<String, String> fields = new HashMap<String, String>();
        fields.put("authorizeUrl", config.getAuthorizeUrl());
        fields.put("tokenUrl", config.getTokenUrl());
        fields.put("deviceAuthorizationUrl", config.getDeviceAuthorizationUrl());
        fields.put("clientId", config.getClientId());
        fields.put("redirectUri", config.getRedirectUri());
        fields.put("scopes", config.getScopes());
        fields.put("usePkce", config.isUsePkce() ? "true" : "false");
        fields.put("protocolName", config.getProtocolName());
        fields.put("protocolVersion", config.getProtocolVersion());
        return Json.stringify(fields);
    }

    public void deleteAccount(UUID id) throws Exception {
        ProviderAccount account = accounts.find(id);
        if (account != null && account.getCredentialRef().length() > 0) {
            credentials.delete(account.getCredentialRef());
        }
        if (account != null && ("oauth-authorization-code-pkce".equals(account.getAuthType())
                || "device-code".equals(account.getAuthType()))) {
            String refreshRef = Json.field(account.getMetadataJson(), "refreshRef");
            if (refreshRef.length() > 0) {
                credentials.delete(refreshRef);
            }
            oauthSessions.remove(Ids.text(id));
        }
        authStates.remove(Ids.text(id));
        accounts.delete(id);
    }

    public List<ProviderAccount> listAccounts() {
        return accounts.list();
    }

    public List<ModelDescriptor> models(UUID accountId) {
        return accounts.models(accountId);
    }

    public ProviderAdapter adapter(ProviderAccount account) {
        if (account == null) {
            return null;
        }
        refreshOAuthIfExpired(account);
        String key = account.getProviderId() + "|" + account.getEndpoint();
        ProviderAdapter cached = adapters.get(key);
        if (cached != null) {
            return cached;
        }
        ProviderDescriptor descriptor = profiles.get(account.getProviderId());
        if (descriptor == null) {
            descriptor = new ProviderDescriptor();
            descriptor.setId(account.getProviderId());
            descriptor.setDisplayName(account.getProviderId());
            descriptor.setProtocol("openai-compatible");
        }
        ProviderDescriptor effective = new ProviderDescriptor();
        effective.setId(descriptor.getId());
        effective.setDisplayName(descriptor.getDisplayName());
        effective.setProtocol(descriptor.getProtocol());
        effective.setBaseUrl(account.getEndpoint());
        effective.setAuthType(account.getAuthType());
        effective.setModelsPath(descriptor.getModelsPath());
        effective.setMetadataJson(descriptor.getMetadataJson());
        ProviderAdapter adapter = ProviderRouter.create(effective, credentials);
        adapters.put(key, adapter);
        return adapter;
    }

    /**
     * Refreshes an expired OAuth access token before any adapter can read it.
     * Token values are never copied into notes or logs.
     */
    private void refreshOAuthIfExpired(ProviderAccount account) {
        if (!isOAuth(account.getAuthType())) {
            return;
        }
        AuthState state = authState(account.getId());
        try {
            OAuthSession session = oauthSession(account.getId());
            synchronized (session) {
                if (!session.isExpired()) {
                    state.observeExpiry(session.getExpiresAt());
                    return;
                }
                OAuthConfig config = oauthConfig(account.getId());
                session.refresh(config);
                state.markRefreshed(session.getExpiresAt(), System.currentTimeMillis());
                recordAuthLifecycle(account.getId(), true, "");
            }
        } catch (Exception error) {
            // Why: only a normalized kind is stored; provider text can echo tokens.
            String kind = errorKind(error);
            boolean changed = !kind.equals(state.getLastErrorKind()) || state.getLastErrorAt() == 0L;
            state.markFailed(kind, System.currentTimeMillis());
            if (changed) {
                recordAuthLifecycle(account.getId(), false, kind);
            }
            lastRoutingNote = "OAuth credentials could not be refreshed; "
                + "re-authenticate the account.";
        }
    }

    private static String errorKind(Exception error) {
        if (error instanceof OAuthException) {
            String code = ((OAuthException) error).getCode();
            if ("missing_credentials".equals(code)) {
                return AuthState.ERROR_MISSING_CREDENTIALS;
            }
            return AuthState.ERROR_REJECTED;
        }
        if (error instanceof java.net.ConnectException
                || error instanceof java.net.UnknownHostException
                || error instanceof java.net.http.HttpTimeoutException) {
            return AuthState.ERROR_NETWORK;
        }
        return AuthState.ERROR_UNKNOWN;
    }

    /** Refresh lifecycle for one account; it never contains token material. */
    public AuthState authState(UUID id) {
        if (id == null) {
            return new AuthState();
        }
        String key = id.toString();
        AuthState state = authStates.get(key);
        if (state == null) {
            state = new AuthState();
            AuthState previous = authStates.putIfAbsent(key, state);
            if (previous != null) {
                state = previous;
            }
        }
        return state;
    }

    private static boolean isOAuth(String authType) {
        return "oauth-authorization-code-pkce".equals(authType) || "device-code".equals(authType);
    }

    public int discover(UUID accountId) throws Exception {
        ProviderAccount account = accounts.find(accountId);
        if (account == null) {
            return 0;
        }
        ProviderAdapter adapter = adapter(account);
        List<ModelDescriptor> models;
        try {
            models = adapter.discoverModels(account)
                .toCompletableFuture().get(30, TimeUnit.SECONDS);
            recordHealth(accountId, ProviderHealth.healthy(System.currentTimeMillis()));
            recordRequestSuccess(accountId);
        } catch (Exception error) {
            recordHealth(accountId, ProviderHealth.unhealthy(
                error.getMessage(), System.currentTimeMillis()));
            recordRequestFailure(accountId, errorKindOf(error), null);
            throw error;
        }
        Map<String, ModelDescriptor> advertised = new HashMap<String, ModelDescriptor>();
        for (int index = 0; index < models.size(); index++) {
            advertised.put(models.get(index).getId(), models.get(index));
        }
        Map<String, ModelDescriptor> known = new HashMap<String, ModelDescriptor>();
        List<ModelDescriptor> existing = accounts.models(accountId);
        for (int index = 0; index < existing.size(); index++) {
            ModelDescriptor model = existing.get(index);
            known.put(model.getId(), model);
            if (!advertised.containsKey(model.getId())
                    && !"unavailable".equals(model.getAvailabilityStatus())) {
                // Keep the row for history but stop presenting it as usable.
                model.setAvailabilityStatus("unavailable");
                accounts.saveModel(model);
            }
        }
        int saved = 0;
        for (int index = 0; index < models.size(); index++) {
            ModelDescriptor model = models.get(index);
            model.setAccountId(Ids.text(accountId));
            ModelDescriptor previous = known.get(model.getId());
            if (previous != null && "unavailable".equals(previous.getAvailabilityStatus())
                    && model.getAvailabilityStatus().length() == 0) {
                model.setAvailabilityStatus("available");
            }
            accounts.saveModel(model);
            saved++;
        }
        return saved;
    }

    /** Catalog files are untrusted input, so both size and entry count are bounded. */
    public static final long MAX_CATALOG_FILE_BYTES = 4L * 1024L * 1024L;
    public static final int MAX_CATALOG_ENTRIES = 5000;

    /**
     * Imports a user-selected catalog file into one account. The file only ever
     * supplies model metadata; credentials and endpoints are never read from it.
     */
    public ImportResult importCatalog(ProviderAccount account, Path file) throws Exception {
        if (account == null) {
            throw new java.io.IOException("Choose a provider account first.");
        }
        String json = readCatalogFile(file);
        ProviderDescriptor descriptor = profiles.get(account.getProviderId());
        if (descriptor == null) {
            descriptor = new ProviderDescriptor();
            descriptor.setId(account.getProviderId() == null ? "" : account.getProviderId());
            descriptor.setDisplayName(account.getProviderId());
        }
        ModelFactory.CatalogParse parsed = ModelFactory.parseCatalog(json, descriptor, account);
        if (parsed.getEntryCount() > MAX_CATALOG_ENTRIES) {
            throw new java.io.IOException("The catalog file has more than "
                + MAX_CATALOG_ENTRIES + " entries.");
        }
        Map<String, ModelDescriptor> known = new HashMap<String, ModelDescriptor>();
        List<ModelDescriptor> existing = accounts.models(account.getId());
        for (int index = 0; index < existing.size(); index++) {
            known.put(existing.get(index).getId(), existing.get(index));
        }
        ArrayList<String> errors = new ArrayList<String>(parsed.getErrors());
        int added = 0;
        int updated = 0;
        List<ModelDescriptor> imported = parsed.getModels();
        for (int index = 0; index < imported.size(); index++) {
            ModelDescriptor model = imported.get(index);
            model.setAccountId(Ids.text(account.getId()));
            try {
                accounts.saveModel(model);
                if (known.containsKey(model.getId())) {
                    updated++;
                } else {
                    added++;
                }
            } catch (RuntimeException error) {
                errors.add(model.getId() + ": " + error.getMessage());
            }
        }
        return new ImportResult(added, updated, parsed.getSkipped(), errors);
    }

    /**
     * Applies community metadata keyed by model id across every account. Values
     * already reported by a provider are kept; unknown ids are counted.
     */
    public OverlayResult applyCommunityMetadata(Path file) throws Exception {
        String json = readCatalogFile(file);
        Map<String, String> entries = Json.object(json);
        String wrapped = entries.get("models");
        if (wrapped != null && wrapped.startsWith("{")) {
            entries = Json.object(wrapped);
        }
        Map<String, ArrayList<ModelDescriptor>> byId =
            new HashMap<String, ArrayList<ModelDescriptor>>();
        List<ProviderAccount> all = accounts.list();
        for (int index = 0; index < all.size(); index++) {
            List<ModelDescriptor> found = accounts.models(all.get(index).getId());
            for (int modelIndex = 0; modelIndex < found.size(); modelIndex++) {
                ModelDescriptor model = found.get(modelIndex);
                ArrayList<ModelDescriptor> targets = byId.get(model.getId());
                if (targets == null) {
                    targets = new ArrayList<ModelDescriptor>();
                    byId.put(model.getId(), targets);
                }
                targets.add(model);
            }
        }
        int applied = 0;
        int updated = 0;
        int ignored = 0;
        ArrayList<String> errors = new ArrayList<String>();
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            String id = entry.getKey();
            if (!ModelFactory.validModelId(id)) {
                ignored++;
                continue;
            }
            ArrayList<ModelDescriptor> targets = byId.get(id);
            if (targets == null || targets.size() == 0) {
                ignored++;
                continue;
            }
            applied++;
            for (int index = 0; index < targets.size(); index++) {
                ModelDescriptor model = targets.get(index);
                try {
                    if (ModelFactory.applyOverlay(model, entry.getValue())) {
                        accounts.saveModel(model);
                        updated++;
                    }
                } catch (java.io.IOException error) {
                    errors.add(id + ": " + error.getMessage());
                }
            }
        }
        return new OverlayResult(applied, updated, ignored, errors);
    }

    private static String readCatalogFile(Path file) throws java.io.IOException {
        if (file == null) {
            throw new java.io.IOException("No file was selected.");
        }
        if (!Files.isRegularFile(file)) {
            throw new java.io.IOException("The selected file was not found.");
        }
        if (Files.size(file) > MAX_CATALOG_FILE_BYTES) {
            throw new java.io.IOException("The selected file is larger than 4 MiB.");
        }
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    /** Outcome of importing a catalog file into one account. */
    public static final class ImportResult {

        private final int added;
        private final int updated;
        private final int skipped;
        private final List<String> errors;

        ImportResult(int added, int updated, int skipped, List<String> errors) {
            this.added = added;
            this.updated = updated;
            this.skipped = skipped;
            this.errors = errors;
        }

        public int getAdded() {
            return added;
        }

        public int getUpdated() {
            return updated;
        }

        public int getSkipped() {
            return skipped;
        }

        public List<String> getErrors() {
            return errors;
        }

        /** Honest one-line summary for the UI. */
        public String summary() {
            return added + " added, " + updated + " updated, " + skipped
                + " skipped, " + errors.size() + " errors";
        }
    }

    /** Outcome of overlaying community metadata across all accounts. */
    public static final class OverlayResult {

        private final int applied;
        private final int updated;
        private final int ignored;
        private final List<String> errors;

        OverlayResult(int applied, int updated, int ignored, List<String> errors) {
            this.applied = applied;
            this.updated = updated;
            this.ignored = ignored;
            this.errors = errors;
        }

        public int getApplied() {
            return applied;
        }

        public int getUpdated() {
            return updated;
        }

        public int getIgnored() {
            return ignored;
        }

        public List<String> getErrors() {
            return errors;
        }

        /** Honest one-line summary for the UI. */
        public String summary() {
            return applied + " ids matched, " + updated + " models updated, "
                + ignored + " ids ignored, " + errors.size() + " errors";
        }
    }

    public String resolveModel(ProviderAccount account, String requestedId) {
        return resolveModel(account, requestedId, new RoutingRequirements());
    }

    /**
     * Resolves a requested model. Substitution only happens when fallback was
     * explicitly enabled; candidates are ranked by modality, tools, context,
     * health, locality, preference and finally cost when pricing is known.
     */
    public String resolveModel(ProviderAccount account, String requestedId,
                               RoutingRequirements requirements) {
        lastRoutingNote = "";
        if (account == null || requestedId == null || requestedId.length() == 0) {
            return requestedId;
        }
        RoutingRequirements wanted = requirements == null ? new RoutingRequirements() : requirements;
        List<ModelDescriptor> available = models(account.getId());
        for (int index = 0; index < available.size(); index++) {
            if (requestedId.equals(available.get(index).getId())) {
                return requestedId;
            }
        }
        List<ModelDescriptor> ranked = rankCandidates(available, wanted);
        if (fallbackEnabled && ranked.size() > 0) {
            String replacement = ranked.get(0).getId();
            lastRoutingNote = "Requested model unavailable; used " + replacement
                + " under the configured fallback policy (ranked by modality, tools, context,"
                + " health, locality, preference, cost).";
            return replacement;
        }
        lastRoutingNote = "Requested model was not found in the discovered catalog; "
            + "sending the identifier verbatim to the provider.";
        return requestedId;
    }

    private List<ModelDescriptor> rankCandidates(List<ModelDescriptor> available,
                                                 RoutingRequirements requirements) {
        ArrayList<RankedCandidate> ranked = new ArrayList<RankedCandidate>();
        for (int index = 0; index < available.size(); index++) {
            ModelDescriptor model = available.get(index);
            if ("unavailable".equals(model.getAvailabilityStatus())) {
                continue;
            }
            ranked.add(rank(model, requirements));
        }
        Collections.sort(ranked, new CandidateComparator());
        ArrayList<ModelDescriptor> result = new ArrayList<ModelDescriptor>();
        for (int index = 0; index < ranked.size(); index++) {
            result.add(ranked.get(index).model);
        }
        return result;
    }

    private RankedCandidate rank(ModelDescriptor model, RoutingRequirements requirements) {
        RankedCandidate candidate = new RankedCandidate();
        candidate.model = model;
        candidate.modality = modalityScore(model, requirements.getRequiredInputModality());
        candidate.tools = toolsScore(model, requirements.isRequireTools());
        candidate.context = contextScore(model, requirements.getRequiredContextTokens());
        candidate.health = healthScore(model);
        candidate.local = requirements.isPreferLocal() && !isLocal(model) ? 1 : 0;
        String preferred = requirements.getPreferredModelId();
        candidate.preference = preferred.length() > 0 && !preferred.equals(model.getId()) ? 1 : 0;
        candidate.cost = costScore(model);
        return candidate;
    }

    private int modalityScore(ModelDescriptor model, String required) {
        if (required == null || required.length() == 0) {
            return 0;
        }
        String modalities = model.getInputModalities();
        if (containsModality(modalities, required)) {
            return 0;
        }
        return modalities.length() == 0 ? 1 : 2;
    }

    private boolean containsModality(String list, String wanted) {
        if (list == null || list.length() == 0) {
            return false;
        }
        String[] parts = list.split(",");
        for (int index = 0; index < parts.length; index++) {
            if (wanted.equalsIgnoreCase(parts[index].trim())) {
                return true;
            }
        }
        return false;
    }

    private int toolsScore(ModelDescriptor model, boolean required) {
        if (!required) {
            return 0;
        }
        com.tetherolide.domain.ModelCapabilities capabilities = model.getCapabilities();
        if (capabilities.isToolsKnown()) {
            return capabilities.isTools() ? 0 : 2;
        }
        return 1;
    }

    private int contextScore(ModelDescriptor model, long required) {
        if (required <= 0) {
            return 0;
        }
        return model.getContextWindow() >= required ? 0 : 1;
    }

    private int healthScore(ModelDescriptor model) {
        UUID accountId = parseId(model.getAccountId());
        ProviderHealth health = lastHealth(accountId);
        if (health.isHealthy()) {
            return 0;
        }
        return ProviderHealth.UNKNOWN.equals(health.getState()) ? 1 : 2;
    }

    private UUID parseId(String value) {
        if (value == null || value.length() == 0) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private boolean isLocal(ModelDescriptor model) {
        UUID accountId = parseId(model.getAccountId());
        if (accountId == null) {
            return false;
        }
        ProviderAccount account = accounts.find(accountId);
        if (account == null || account.getEndpoint() == null) {
            return false;
        }
        String endpoint = account.getEndpoint().toLowerCase();
        return endpoint.contains("localhost") || endpoint.contains("127.0.0.1")
            || endpoint.contains("0.0.0.0") || endpoint.contains("[::1]");
    }

    private double costScore(ModelDescriptor model) {
        String price = model.getInputPricePerMillion();
        if (price == null || price.length() == 0) {
            return Double.MAX_VALUE;
        }
        try {
            return Double.parseDouble(price.trim());
        } catch (NumberFormatException unknown) {
            return Double.MAX_VALUE;
        }
    }

    /** Optional constraints and preferences for transparent model routing. */
    public static final class RoutingRequirements {

        private String requiredInputModality = "";
        private long requiredContextTokens;
        private boolean requireTools;
        private boolean preferLocal;
        private String preferredModelId = "";

        public String getRequiredInputModality() {
            return requiredInputModality;
        }

        public void setRequiredInputModality(String value) {
            this.requiredInputModality = value == null ? "" : value;
        }

        public long getRequiredContextTokens() {
            return requiredContextTokens;
        }

        public void setRequiredContextTokens(long value) {
            this.requiredContextTokens = value;
        }

        public boolean isRequireTools() {
            return requireTools;
        }

        public void setRequireTools(boolean value) {
            this.requireTools = value;
        }

        public boolean isPreferLocal() {
            return preferLocal;
        }

        public void setPreferLocal(boolean value) {
            this.preferLocal = value;
        }

        public String getPreferredModelId() {
            return preferredModelId;
        }

        public void setPreferredModelId(String value) {
            this.preferredModelId = value == null ? "" : value;
        }
    }

    private static final class RankedCandidate {

        private ModelDescriptor model;
        private int modality;
        private int tools;
        private int context;
        private int health;
        private int local;
        private int preference;
        private double cost;
    }

    /** Orders by the documented routing criteria, cheapest only as a last tie-break. */
    private static final class CandidateComparator implements Comparator<RankedCandidate> {

        public int compare(RankedCandidate left, RankedCandidate right) {
            int result = Integer.compare(left.modality, right.modality);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.tools, right.tools);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.context, right.context);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.health, right.health);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.local, right.local);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.preference, right.preference);
            if (result != 0) {
                return result;
            }
            return Double.compare(left.cost, right.cost);
        }
    }

    public InferenceHandle execute(com.tetherolide.provider.InferenceRequest request,
                                   StreamListener listener) {
        ProviderAdapter adapter = adapter(request.getAccount());
        return adapter.execute(request, listener);
    }
}
