package com.tetherolide.provider;

/** One message in an inference request. */
public class RequestMessage {

    private String role;
    private String content;

    public RequestMessage() {
        this.role = "user";
        this.content = "";
    }

    public RequestMessage(String roleValue, String contentValue) {
        this.role = roleValue;
        this.content = contentValue;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String value) {
        this.role = value;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String value) {
        this.content = value;
    }
}
