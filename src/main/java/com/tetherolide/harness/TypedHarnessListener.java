package com.tetherolide.harness;

/**
 * Listener that also receives classified events. The raw method and payload
 * are still delivered through {@link HarnessListener#onEvent}.
 */
public interface TypedHarnessListener extends HarnessListener {

    void onTypedEvent(HarnessEvent event);
}
