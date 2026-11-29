package com.tetherolide.app;

import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.ProviderProfiles;
import com.tetherolide.provider.StreamListener;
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

    public ProviderDescriptor profile(String id) {
        return profiles.get(id);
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
        accounts.save(account);
        return account;
    }

    public void deleteAccount(UUID id) throws Exception {
        ProviderAccount account = accounts.find(id);
        if (account != null && account.getCredentialRef().length() > 0) {
            credentials.delete(account.getCredentialRef());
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

    public int discover(UUID accountId) throws Exception {
        ProviderAccount account = accounts.find(accountId);
        if (account == null) {
            return 0;
        }
        ProviderAdapter adapter = adapter(account);
        List<ModelDescriptor> models = adapter.discoverModels(account)
            .toCompletableFuture().get(30, TimeUnit.SECONDS);
        int saved = 0;
        for (int index = 0; index < models.size(); index++) {
            ModelDescriptor model = models.get(index);
            model.setAccountId(Ids.text(accountId));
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
