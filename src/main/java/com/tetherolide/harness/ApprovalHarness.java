package com.tetherolide.harness;

import java.util.List;

/** Optional capability: list and answer approvals requested by a harness. */
public interface ApprovalHarness {

    /** Snapshot of approvals that are still waiting for a decision. */
    List<HarnessApproval> pendingApprovals();

    /**
     * Answers one pending approval. Adapters that cannot reach the upstream
     * request must throw with the exact transport support they need.
     */
    void resolveApproval(String sessionId, String approvalId, boolean approved,
                         String feedback) throws Exception;
}
