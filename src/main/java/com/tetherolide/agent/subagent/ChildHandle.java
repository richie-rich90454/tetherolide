package com.tetherolide.agent.subagent;

import com.tetherolide.agent.AgentExecutionTask;
import com.tetherolide.domain.AgentRun;
import java.util.concurrent.atomic.AtomicBoolean;

/** One submitted child with its runner, callback and final result. */
class ChildHandle {

    private final AgentRun run;
    private SubagentRequest request;
    private SubagentListener listener;
    private final AtomicBoolean finished = new AtomicBoolean(false);
    private AgentExecutionTask task;
    private SubagentRunWrapper wrapper;
    private volatile SubagentResult result;

    ChildHandle(AgentRun runValue, SubagentRequest requestValue, SubagentListener listenerValue) {
        this.run = runValue;
        this.request = requestValue;
        this.listener = listenerValue;
    }

    AgentRun getRun() {
        return run;
    }

    SubagentRequest getRequest() {
        return request;
    }

    SubagentListener getListener() {
        return listener;
    }

    AgentExecutionTask getTask() {
        return task;
    }

    void setTask(AgentExecutionTask value) {
        this.task = value;
    }

    SubagentRunWrapper getWrapper() {
        return wrapper;
    }

    void setWrapper(SubagentRunWrapper value) {
        this.wrapper = value;
    }

    SubagentResult getResult() {
        return result;
    }

    void setResult(SubagentResult value) {
        this.result = value;
    }

    boolean finish() {
        return finished.compareAndSet(false, true);
    }

    /** Drops the heavy runner graph after completion while keeping the result for aggregation. */
    void release() {
        this.task = null;
        this.wrapper = null;
        this.request = null;
        this.listener = null;
    }
}
