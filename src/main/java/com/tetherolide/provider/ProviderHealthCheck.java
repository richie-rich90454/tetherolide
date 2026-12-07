package com.tetherolide.provider;

import com.tetherolide.domain.ProviderAccount;
import java.util.concurrent.CompletionStage;

/**
 * Optional capability of adapters that can report account health.
 *
 * Kept separate from {@link ProviderAdapter} so lightweight adapters and test
 * doubles do not have to implement a probe they do not support. Callers must
 * check for this interface and treat its absence as an unknown health state.
 */
public interface ProviderHealthCheck {

    /**
     * Probes the account and reports a credential-free health state.
     * Implementations resolve the stage with a {@link ProviderHealth} value
     * rather than failing it, so callers can always store the observation.
     */
    CompletionStage<ProviderHealth> health(ProviderAccount account);
}
