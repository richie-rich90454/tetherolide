package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProviderProfilesTest {

    @Test
    void loadsAtLeastThirtyDocumentedProfiles() throws IOException {
        List<ProviderDescriptor> profiles = ProviderProfiles.load();
        assertTrue(profiles.size() >= 30);
        for (int index = 0; index < profiles.size(); index++) {
            ProviderDescriptor profile = profiles.get(index);
            assertTrue(profile.isBuiltIn());
            assertTrue(profile.getId().length() > 0);
            assertTrue(profile.getProtocol().length() > 0);
            assertTrue(profile.getAuthType().length() > 0);
        }
    }

    @Test
    void findsProfilesByHashMapLookup() throws IOException {
        ProviderDescriptor openAi = ProviderProfiles.find("openai");
        assertNotNull(openAi);
        assertEquals("https://api.openai.com", openAi.getBaseUrl());
        ProviderDescriptor ollama = ProviderProfiles.find("ollama");
        assertNotNull(ollama);
        assertEquals("ollama", ollama.getProtocol());
        assertEquals("/api/tags", ollama.getModelsPath());
        ProviderDescriptor go = ProviderProfiles.find("opencode-go");
        assertNotNull(go);
        assertTrue(go.getBaseUrl().contains("opencode.ai"));
    }
}
