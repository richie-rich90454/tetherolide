package com.tetherolide.agent;

import java.util.ArrayList;
import java.util.List;

/** One bounded unit of work in an agent plan. */
public class PlanStep {

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_ACTIVE = "active";
    public static final String STATUS_COMPLETED = "completed";

    private String id;
    private String description;
    private ArrayList<String> dependsOn;
    private String risk;
    private String status;

    public PlanStep() {
        this.id = "";
        this.description = "";
        this.dependsOn = new ArrayList<String>();
        this.risk = "medium";
        this.status = STATUS_PENDING;
    }

    public String getId() {
        return id;
    }

    public void setId(String value) {
        this.id = value == null ? "" : value;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String value) {
        this.description = value == null ? "" : value;
    }

    public List<String> getDependsOn() {
        return dependsOn;
    }

    public void setDependsOn(List<String> values) {
        this.dependsOn = new ArrayList<String>();
        if (values == null) {
            return;
        }
        for (int index = 0; index < values.size(); index++) {
            String value = values.get(index);
            if (value != null && value.length() > 0) {
                this.dependsOn.add(value);
            }
        }
    }

    public String getRisk() {
        return risk;
    }

    public void setRisk(String value) {
        this.risk = value == null || value.length() == 0 ? "medium" : value;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String value) {
        this.status = value == null || value.length() == 0 ? STATUS_PENDING : value;
    }
}
