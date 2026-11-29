package com.tetherolide.provider;

/** Named callback for asynchronous inference output. */
public interface StreamListener {

    void onChunk(InferenceChunk chunk);

    void onError(Throwable error);

    void onComplete();
}
