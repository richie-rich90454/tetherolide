package com.tetherolide.provider;

import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Every shipped profile must be complete, unique and honest about templates. */
public final class ProviderProfileValidityTest {

    @Test
    public void everyProfileHasTheRequiredFields() throws IOException {
        List<ProviderDescriptor> profiles = ProviderProfiles.load();
        Assertions.assertTrue(profiles.size() >= 40);
        for (int index = 0; index < profiles.size(); index++) {
            ProviderDescriptor profile = profiles.get(index);
            Assertions.assertTrue(profile.getId().length() > 0, "missing id");
            Assertions.assertTrue(profile.getDisplayName().length() > 0,
                "missing displayName for " + profile.getId());
            Assertions.assertTrue(profile.getProtocol().length() > 0,
                "missing protocol for " + profile.getId());
            boolean requiresEndpoint = requiresEndpoint(profile);
            if (profile.getBaseUrl().length() == 0) {
                Assertions.assertTrue(requiresEndpoint,
                    "empty baseUrl without requiresEndpoint for " + profile.getId());
            } else {
                Assertions.assertTrue(profile.getBaseUrl().startsWith("https://")
                    || profile.getBaseUrl().startsWith("http://"),
                    "baseUrl is not an HTTP URL for " + profile.getId());
                Assertions.assertFalse(requiresEndpoint,
                    "template flag on a profile with a fixed baseUrl for " + profile.getId());
            }
        }
    }

    @Test
    public void profileIdsAreUnique() throws IOException {
        List<ProviderDescriptor> profiles = ProviderProfiles.load();
        HashMap<String, Integer> seen = new HashMap<String, Integer>();
        for (int index = 0; index < profiles.size(); index++) {
            String id = profiles.get(index).getId();
            Assertions.assertNull(seen.get(id), "duplicate profile id: " + id);
            seen.put(id, Integer.valueOf(index));
        }
    }

    @Test
    public void newlyCoveredProvidersArePresent() throws IOException {
        String[] expected = {
            "azure-openai", "google-vertex-ai", "cloudflare-workers-ai",
            "alibaba-dashscope", "baidu-qianfan", "runpod"
        };
        for (int index = 0; index < expected.length; index++) {
            Assertions.assertNotNull(ProviderProfiles.find(expected[index]),
                "missing profile " + expected[index]);
        }
    }

    @Test
    public void endpointTemplatesAreMarkedAsPlaceholders() throws IOException {
        String[] templates = {
            "azure-openai", "google-vertex-ai", "cloudflare-workers-ai", "runpod"
        };
        for (int index = 0; index < templates.length; index++) {
            ProviderDescriptor profile = ProviderProfiles.find(templates[index]);
            Assertions.assertTrue(requiresEndpoint(profile), templates[index]);
            Assertions.assertEquals("", profile.getBaseUrl(), templates[index]);
            Assertions.assertEquals("true",
                Json.field(profile.getMetadataJson(), "placeholder"), templates[index]);
        }
    }

    private static boolean requiresEndpoint(ProviderDescriptor profile) throws IOException {
        return Json.bool(Json.field(profile.getMetadataJson(), "requiresEndpoint"));
    }
}
