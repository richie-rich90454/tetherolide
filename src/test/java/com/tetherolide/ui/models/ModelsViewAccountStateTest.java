package com.tetherolide.ui.models;

import com.tetherolide.domain.ProviderAccount;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Per-account state labels are honest about missing values. */
public final class ModelsViewAccountStateTest {

    @Test
    public void emptyStateIsReportedAsNotRecorded() {
        ProviderAccount account = new ProviderAccount();
        Assertions.assertEquals("none recorded", ModelsView.lastErrorLabel(account));
        Assertions.assertEquals("not recorded", ModelsView.lastSuccessLabel(account));
        Assertions.assertEquals("no quota note", ModelsView.quotaLabel(account));
        Assertions.assertEquals("no auth activity recorded", ModelsView.authLabel(account));
        Assertions.assertEquals("none recorded", ModelsView.lastErrorLabel(null));
        Assertions.assertEquals("never", ModelsView.timeLabel(0L));
    }

    @Test
    public void recordedStateIsShownWithItsTimestamp() {
        ProviderAccount account = new ProviderAccount();
        account.setLastErrorKind("AUTH");
        account.setLastErrorAt(1000L);
        account.setLastSuccessAt(2000L);
        account.setQuotaNote("5 requests per minute");
        account.setAuthErrorKind("rejected");
        account.setAuthErrorAt(3000L);

        Assertions.assertTrue(ModelsView.lastErrorLabel(account).startsWith("AUTH at "));
        Assertions.assertEquals(ModelsView.timeLabel(2000L),
            ModelsView.lastSuccessLabel(account));
        Assertions.assertEquals("5 requests per minute", ModelsView.quotaLabel(account));
        Assertions.assertTrue(ModelsView.authLabel(account).startsWith("error rejected at "));
    }

    @Test
    public void successfulRefreshIsShownWhenThereIsNoAuthError() {
        ProviderAccount account = new ProviderAccount();
        account.setAuthRefreshAt(4000L);
        Assertions.assertEquals("refreshed at " + ModelsView.timeLabel(4000L),
            ModelsView.authLabel(account));
    }
}
