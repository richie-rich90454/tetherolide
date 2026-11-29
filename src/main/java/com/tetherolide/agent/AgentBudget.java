package com.tetherolide.agent;

/** Hard resource limits for one agent run. */
public class AgentBudget {

    private int maxIterations;
    private int timeoutSeconds;
    private int maxOutputTokens;
    private int maxToolCalls;

    public AgentBudget() {
        this.maxIterations = 12;
        this.timeoutSeconds = 300;
        this.maxOutputTokens = 8192;
        this.maxToolCalls = 40;
    }

    public int getMaxIterations() {
        return maxIterations;
    }

    public void setMaxIterations(int value) {
        this.maxIterations = clamp(value, 1, 100);
    }

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(int value) {
        this.timeoutSeconds = clamp(value, 5, 3600);
    }

    public int getMaxOutputTokens() {
        return maxOutputTokens;
    }

    public void setMaxOutputTokens(int value) {
        this.maxOutputTokens = clamp(value, 256, 200000);
    }

    public int getMaxToolCalls() {
        return maxToolCalls;
    }

    public void setMaxToolCalls(int value) {
        this.maxToolCalls = clamp(value, 0, 200);
    }

    private int clamp(int value, int minimum, int maximum) {
        if (value < minimum) {
            return minimum;
        }
        if (value > maximum) {
            return maximum;
        }
        return value;
    }
}
