package com.tetherolide.lab;

/** Named callback for an asynchronous model comparison. */
public interface ComparisonCallback {

    void onComplete(ComparisonResult result);

    void onError(String message);
}
