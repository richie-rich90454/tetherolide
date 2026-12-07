package com.tetherolide.app;

import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.Json;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.ProviderProfiles;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.provider.auth.OAuthConfig;
import com.tetherolide.provider.auth.OAuthSession;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.storage.AccountRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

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
        try {
            OAuthSession session = oauthSession(account.getId());
            synchronized (session) {
                if (!session.isExpired()) {
                    return;
                }
                OAuthConfig config = oauthConfig(account.getId());
                session.refresh(config);
            }
        } catch (Exception error) {
            lastRoutingNote = "OAuth credentials could not be refreshed; "
                + "re-authenticate the account.";
        }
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
        List<ModelDescriptor> models = adapter.discoverModels(account)
            .toCompletableFuture().get(30, TimeUnit.SECONDS);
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

    public String resolveModel(ProviderAccount account, String requestedId) {
        lastRoutingNote = "";
        if (account == null || requestedId == null || requestedId.length() == 0) {
            return requestedId;
        }
        List<ModelDescriptor> available = models(account.getId());
        for (int index = 0; index < available.size(); index++) {
            if (requestedId.equals(available.get(index).getId())) {
                return requestedId;
            }
        }
        if (fallbackEnabled && available.size() > 0) {
            String replacement = available.get(0).getId();
            lastRoutingNote = "Requested model unavailable; used " + replacement
                + " under the configured fallback policy.";
            return replacement;
        }
        lastRoutingNote = "Requested model was not found in the discovered catalog; "
            + "sending the identifier verbatim to the provider.";
        return requestedId;
    }

    public InferenceHandle execute(com.tetherolide.provider.InferenceRequest request,
                                   StreamListener listener) {
        ProviderAdapter adapter = adapter(request.getAccount());
        return adapter.execute(request, listener);
    }
}
