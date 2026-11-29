package com.tetherolide.harness;

/** Canonical contract for native and external execution engines. */
public interface HarnessAdapter {

    HarnessDescriptor descriptor();

    String createSession(String workspace) throws Exception;

    void submit(String sessionId, String prompt, HarnessListener listener) throws Exception;

    void cancel(String sessionId) throws Exception;

    void terminate(String sessionId) throws Exception;
}
