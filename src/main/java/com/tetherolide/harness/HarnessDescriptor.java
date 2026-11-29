package com.tetherolide.harness;

/** Identity and capability declaration for an execution harness. */
public class HarnessDescriptor {

    private String id;
    private String displayName;
    private String version;
    private boolean experimental;
    private boolean available;

    public HarnessDescriptor() {
        this.id = "";
        this.displayName = "";
        this.version = "";
    }

    public String getId() {
        return id;
    }

    public void setId(String value) {
        this.id = value;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String value) {
        this.displayName = value;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String value) {
        this.version = value;
    }

    public boolean isExperimental() {
        return experimental;
    }

    public void setExperimental(boolean value) {
        this.experimental = value;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean value) {
        this.available = value;
    }
}
