package com.tetherolide.provider;

import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Coverage invariants for the shipped provider profiles. */
public final class ProviderCoverageTest {

    /** Every protocol the ProviderRouter can dispatch, i.e. the compatibility matrix set. */
    private static final Set<String> ROUTABLE_PROTOCOLS = Set.of(
            "openai-compatible", "anthropic", "gemini", "openai-responses",
            "generic-http", "bedrock", "ollama", "replicate", "watsonx");

    @Test
    public void everyProfileHasAUniqueIdNameProtocolAndEndpoint() throws IOException {
        List<ProviderDescriptor> profiles = ProviderProfiles.load();
        Set<String> ids = new HashSet<String>();
        for (int index = 0; index < profiles.size(); index++) {
            ProviderDescriptor profile = profiles.get(index);
            Assertions.assertTrue(ids.add(profile.getId()),
                    "duplicate profile id: " + profile.getId());
            Assertions.assertFalse(profile.getDisplayName().isBlank(),
                    "missing displayName for " + profile.getId());
            Assertions.assertTrue(ROUTABLE_PROTOCOLS.contains(profile.getProtocol()),
                    "unsupported protocol '" + profile.getProtocol() + "' for " + profile.getId());
            Assertions.assertTrue(profile.getBaseUrl().length() > 0 || requiresEndpoint(profile),
                    "no baseUrl and not an endpoint template: " + profile.getId());
        }
    }

    @Test
    public void everyRoutableProtocolHasAtLeastOneProfile() throws IOException {
        Set<String> covered = new HashSet<String>();
        List<ProviderDescriptor> profiles = ProviderProfiles.load();
        for (int index = 0; index < profiles.size(); index++) {
            covered.add(profiles.get(index).getProtocol());
        }
        for (String protocol : ROUTABLE_PROTOCOLS) {
            Assertions.assertTrue(covered.contains(protocol),
                    "compatibility matrix protocol has no profile: " + protocol);
        }
    }

    private static boolean requiresEndpoint(ProviderDescriptor profile) throws IOException {
        return Json.bool(Json.field(profile.getMetadataJson(), "requiresEndpoint"));
    }
}
