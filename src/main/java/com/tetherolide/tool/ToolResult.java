package com.tetherolide.tool;

/** Result of one tool invocation. */
public class ToolResult {

    private boolean ok;
    private String output;
    private String error;
    private String dataJson;

    public ToolResult() {
        this.output = "";
        this.error = "";
        this.dataJson = "{}";
    }

    public static ToolResult success(String text) {
        ToolResult result = new ToolResult();
        result.ok = true;
        result.output = text;
        return result;
    }

    public static ToolResult failure(String message) {
        ToolResult result = new ToolResult();
        result.ok = false;
        result.error = message;
        return result;
    }

    public boolean isOk() {
        return ok;
    }

    public void setOk(boolean value) {
        this.ok = value;
    }

    public String getOutput() {
        return output;
    }

    public void setOutput(String value) {
        this.output = value;
    }

    public String getError() {
        return error;
    }

    public void setError(String value) {
        this.error = value;
    }

    public String getDataJson() {
        return dataJson;
    }

    public void setDataJson(String value) {
        this.dataJson = value;
    }
}
