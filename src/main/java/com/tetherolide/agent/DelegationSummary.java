package com.tetherolide.agent;

import com.tetherolide.domain.AgentState;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Bounded summary of one delegated child batch, stored inside the parent
 * checkpoint. A restart can read the children that already ran, their final
 * states and a hash of the aggregate output instead of replaying the children.
 */
public final class DelegationSummary {

    public static final int MAX_CHILDREN = 32;
    public static final String CHECKPOINT_KEY = "delegation";

    private UUID parentRunId;
    private AgentState aggregateState;
    private String aggregateHash;
    private final ArrayList<Child> children;

    public DelegationSummary() {
        this.aggregateHash = "";
        this.children = new ArrayList<Child>();
    }

    public UUID getParentRunId() {
        return parentRunId;
    }

    public void setParentRunId(UUID value) {
        this.parentRunId = value;
    }

    public AgentState getAggregateState() {
        return aggregateState;
    }

    public void setAggregateState(AgentState value) {
        this.aggregateState = value;
    }

    public String getAggregateHash() {
        return aggregateHash;
    }

    public void setAggregateHash(String value) {
        this.aggregateHash = value == null ? "" : value;
    }

    public List<Child> getChildren() {
        return children;
    }

    public int childCount() {
        return children.size();
    }

    /** Adds one child while the summary stays under its fixed bound. */
    public void addChild(UUID runId, AgentState state) {
        if (children.size() >= MAX_CHILDREN) {
            return;
        }
        children.add(new Child(runId, state));
    }

    public String toJson() {
        StringBuilder text = new StringBuilder("{\"parent\":");
        text.append(AgentJson.quote(parentRunId == null ? "" : parentRunId.toString()));
        text.append(",\"state\":");
        text.append(AgentJson.quote(aggregateState == null ? "UNKNOWN" : aggregateState.name()));
        text.append(",\"hash\":").append(AgentJson.quote(aggregateHash));
        text.append(",\"children\":[");
        for (int index = 0; index < children.size(); index++) {
            if (index > 0) {
                text.append(',');
            }
            Child child = children.get(index);
            text.append("{\"id\":");
            text.append(AgentJson.quote(child.getRunId() == null ? "" : child.getRunId().toString()));
            text.append(",\"state\":");
            text.append(AgentJson.quote(child.getState() == null ? "UNKNOWN" : child.getState().name()));
            text.append('}');
        }
        return text.append("]}").toString();
    }

    /** Parses a summary produced by toJson; a malformed summary yields an empty one. */
    public static DelegationSummary fromJson(String json) {
        DelegationSummary summary = new DelegationSummary();
        if (json == null || json.length() == 0) {
            return summary;
        }
        String parent = AgentJson.field(json, "parent");
        if (parent.length() > 0) {
            summary.setParentRunId(parseUuid(parent));
        }
        summary.setAggregateState(parseState(AgentJson.field(json, "state")));
        summary.setAggregateHash(AgentJson.field(json, "hash"));
        int arrayStart = AgentJson.arrayStart(json, "children");
        ArrayList<String> objects = AgentJson.objectsBetween(json, arrayStart);
        for (int index = 0; index < objects.size(); index++) {
            String object = objects.get(index);
            summary.addChild(parseUuid(AgentJson.field(object, "id")),
                parseState(AgentJson.field(object, "state")));
        }
        return summary;
    }

    private static UUID parseUuid(String text) {
        if (text == null || text.length() == 0) {
            return null; // why: an absent id has no value
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException error) {
            return null; // why: a malformed id is treated as absent
        }
    }

    private static AgentState parseState(String text) {
        if (text == null || text.length() == 0) {
            return null; // why: an absent state has no value
        }
        try {
            return AgentState.valueOf(text);
        } catch (IllegalArgumentException error) {
            return null; // why: an unknown state name is treated as absent
        }
    }

    /** One delegated child: its run id and the last state the parent observed. */
    public static final class Child {

        private final UUID runId;
        private final AgentState state;

        Child(UUID runIdValue, AgentState stateValue) {
            this.runId = runIdValue;
            this.state = stateValue;
        }

        public UUID getRunId() {
            return runId;
        }

        public AgentState getState() {
            return state;
        }
    }
}
