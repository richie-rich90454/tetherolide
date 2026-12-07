package com.tetherolide.harness;

/** One file or output produced by a harness session. */
public class HarnessArtifact {

    private String id;
    private String name;
    private String mediaType;
    private String location;
    private String content;

    public HarnessArtifact(String idValue, String nameValue) {
        this.id = idValue == null ? "" : idValue;
        this.name = nameValue == null ? "" : nameValue;
        this.mediaType = "";
        this.location = "";
        this.content = "";
    }

    public String getId() {
        return id;
    }

    public void setId(String value) {
        this.id = value;
    }

    public String getName() {
        return name;
    }

    public void setName(String value) {
        this.name = value;
    }

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String value) {
        this.mediaType = value;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String value) {
        this.location = value;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String value) {
        this.content = value;
    }
}
