package com.tetherolide.ui.models;

import com.tetherolide.domain.ProviderAccount;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies manual model entry validation without starting JavaFX. */
public final class ModelsViewManualEntryTest {

    @Test
    public void requiresAnAccount() {
        Assertions.assertNotNull(ModelsView.manualEntryProblem(null, "model-id", "Model"));
    }

    @Test
    public void requiresAModelIdentifier() {
        ProviderAccount account = new ProviderAccount();
        Assertions.assertNotNull(ModelsView.manualEntryProblem(account, "   ", "Model"));
    }

    @Test
    public void requiresADisplayName() {
        ProviderAccount account = new ProviderAccount();
        Assertions.assertNotNull(ModelsView.manualEntryProblem(account, "model-id", "  "));
    }

    @Test
    public void rejectsOverlongValues() {
        ProviderAccount account = new ProviderAccount();
        StringBuilder longId = new StringBuilder();
        for (int index = 0; index < 513; index++) {
            longId.append('x');
        }
        Assertions.assertNotNull(
            ModelsView.manualEntryProblem(account, longId.toString(), "Model"));
    }

    @Test
    public void acceptsACompleteEntry() {
        ProviderAccount account = new ProviderAccount();
        Assertions.assertNull(ModelsView.manualEntryProblem(account, " model-id ", " Model "));
    }
}
