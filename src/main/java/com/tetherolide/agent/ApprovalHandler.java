package com.tetherolide.agent;

import com.tetherolide.policy.PermissionRequest;

/** Interactive approval gate supplied by the UI; false means the user declined. */
public interface ApprovalHandler {

    boolean approve(PermissionRequest request);
}
