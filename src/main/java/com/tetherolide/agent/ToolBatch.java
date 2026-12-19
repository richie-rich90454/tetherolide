package com.tetherolide.agent;

import java.util.ArrayList;

/** One turn's tool calls, split into delegated and directly executed work. */
final class ToolBatch {

    final ArrayList<ToolInvocation> delegations = new ArrayList<ToolInvocation>();
    final ArrayList<String> delegationKeys = new ArrayList<String>();
    boolean succeeded = true;
    int calls;
}
