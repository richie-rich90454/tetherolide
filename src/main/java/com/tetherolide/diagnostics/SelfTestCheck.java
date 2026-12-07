package com.tetherolide.diagnostics;

/** One named, bounded check the self-test runner can execute. */
public interface SelfTestCheck {

    String name();

    SelfTestOutcome run();
}
