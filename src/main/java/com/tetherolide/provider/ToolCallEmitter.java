package com.tetherolide.provider;

import java.util.ArrayList;
import java.util.HashMap;

/** Emits accumulated tool calls once their arguments are complete. */
final class ToolCallEmitter {

    private ToolCallEmitter() {
    }

    static void emit(HashMap<String, ToolCallAccumulator> tools, ArrayList<String> order,
                     HttpInferenceHandle handle, StreamListener listener) {
        for (int index = 0; index < order.size(); index++) {
            ToolCallAccumulator accumulator = tools.get(order.get(index));
            if (accumulator == null || handle.isCancellationRequested()) {
                continue;
            }
            InferenceChunk chunk = new InferenceChunk();
            chunk.setType(InferenceChunk.TOOL_CALL);
            chunk.setToolCallJson(accumulator.toJson());
            listener.onChunk(chunk);
        }
    }
}
