package com.tetherolide.diagnostics;

import java.util.ArrayList;
import java.util.List;

/** Every result from one run plus the aggregate counts and overall status. */
public final class SelfTestReport {

    private final ArrayList<SelfTestResult> results;

    public SelfTestReport(List<SelfTestResult> values) {
        this.results = new ArrayList<SelfTestResult>();
        if (values != null) {
            for (int index = 0; index < values.size(); index++) {
                SelfTestResult result = values.get(index);
                if (result != null) {
                    this.results.add(result);
                }
            }
        }
    }

    /** Defensive copy so the caller cannot change the report. */
    public List<SelfTestResult> getResults() {
        return new ArrayList<SelfTestResult>(this.results);
    }

    public int getPassCount() {
        return count(SelfTestStatus.PASS);
    }

    public int getFailCount() {
        return count(SelfTestStatus.FAIL);
    }

    public int getSkipCount() {
        return count(SelfTestStatus.SKIP);
    }

    private int count(SelfTestStatus wanted) {
        int total = 0;
        for (int index = 0; index < this.results.size(); index++) {
            if (this.results.get(index).getStatus() == wanted) {
                total++;
            }
        }
        return total;
    }

    /** FAIL if anything failed, SKIP when nothing ran, otherwise PASS. */
    public SelfTestStatus getOverallStatus() {
        if (getFailCount() > 0) {
            return SelfTestStatus.FAIL;
        }
        if (getPassCount() == 0) {
            return SelfTestStatus.SKIP;
        }
        return SelfTestStatus.PASS;
    }

    /** True unless at least one check failed. */
    public boolean isSuccessful() {
        return getOverallStatus() != SelfTestStatus.FAIL;
    }

    public String getSummary() {
        return this.results.size() + " check(s): " + getPassCount() + " passed, "
            + getFailCount() + " failed, " + getSkipCount() + " skipped.";
    }
}
