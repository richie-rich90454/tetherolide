package com.tetherolide.ui.chat;

import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.provider.ToolCall;
import com.tetherolide.provider.ToolCallParser;
import com.tetherolide.ui.components.Ui;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

/**
 * Throttled painting of the streamed answer: deltas are appended as Text nodes and
 * coalesced, so each update costs the delta instead of the whole accumulated answer.
 */
abstract class ChatStreamPainter extends ChatStreaming {

    final PauseTransition streamFlush =
        new PauseTransition(Duration.millis(STREAM_FLUSH_MILLIS));
    boolean streamFlushPending;
    int streamTextNodes;

    void updateUsageStatus(TokenUsage usage) {
        if (usage == null) {
            return;
        }
        String text = "Prompt: " + usage.getPromptTokens()
            + "  Completion: " + usage.getCompletionTokens()
            + "  Cached: " + usage.getCachedTokens();
        usageLabel.setText(text);
        lastUsageText = "Tokens: prompt " + usage.getPromptTokens()
            + ", completion " + usage.getCompletionTokens()
            + ", cached " + usage.getCachedTokens();
        if (activeListener == null || activeListener.isComplete()) {
            Ui.setStatus(statusLine, lastUsageText);
        }
    }

    class UpdateBubble implements Runnable {
        public void run() {
            ChatStreamListener listener = activeListener;
            if (listener == null || activeBubble == null) {
                return;
            }
            // At most one flush is scheduled; deltas accumulate in the listener.
            if (streamFlushPending) {
                return;
            }
            streamFlushPending = true;
            streamFlush.playFromStart();
        }
    }

    class StreamFlushHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            streamFlushPending = false;
            flushStream();
        }
    }

    void stopStreamFlush() {
        streamFlush.stop();
        streamFlushPending = false;
    }

    /** Paints the accumulated delta at a throttled rate and merges old Text nodes. */
    void flushStream() {
        ChatStreamListener listener = activeListener;
        Node bubble = activeBubble;
        if (listener == null || !(bubble instanceof TextFlow)) {
            return;
        }
        TextFlow flow = (TextFlow) bubble;
        listener.consumeUpdateFlag();
        if (listener.getError() != null) {
            flow.getChildren().setAll(new Text("Error: " + listener.getError()));
            state.getDiagnostics().recordError(listener.getError());
        } else {
            String delta = listener.consumeNewText();
            if (delta.length() > 0) {
                flow.getChildren().add(new Text(delta));
                streamTextNodes++;
                if (streamTextNodes >= STREAM_COALESCE_NODES) {
                    coalesceStreamText(flow);
                }
            }
        }
        updateUsageStatus(listener.getUsage());
        messageScroll.setVvalue(1.0);
        if (listener.isComplete()) {
            boolean failed = listener.getError() != null;
            finalizeStream();
            if (failed) {
                Ui.setStatusError(statusLine, "Response failed. See the thread for details.");
            }
        }
    }

    void coalesceStreamText(TextFlow flow) {
        StringBuilder combined = new StringBuilder();
        for (int index = 0; index < flow.getChildren().size(); index++) {
            Node child = flow.getChildren().get(index);
            if (child instanceof Text) {
                combined.append(((Text) child).getText());
            }
        }
        flow.getChildren().setAll(new Text(combined.toString()));
        streamTextNodes = 1;
    }

    /** Wraps the answer listener and mirrors tool activity into the thread. */
    class ToolAwareListener implements StreamListener {
        private final ChatStreamListener delegate;

        ToolAwareListener(ChatStreamListener value) {
            this.delegate = value;
        }

        public void onChunk(InferenceChunk chunk) {
            delegate.onChunk(chunk);
            if (chunk == null) {
                return;
            }
            String detail;
            if (InferenceChunk.TOOL_CALL.equals(chunk.getType())) {
                try {
                    ToolCall call = ToolCallParser.parse(chunk.getToolCallJson());
                    detail = "Model requested " + call.getName();
                } catch (java.io.IOException error) {
                    detail = "A malformed tool request was blocked.";
                }
            } else if (InferenceChunk.TOOL_RESULT.equals(chunk.getType())) {
                detail = chunk.getText();
            } else {
                return;
            }
            Platform.runLater(new AddToolEvent(detail));
        }

        public void onError(Throwable error) {
            delegate.onError(error);
        }

        public void onComplete() {
            delegate.onComplete();
        }
    }

    /** Ends the stream; implemented by the view that owns the conversation state. */
    abstract void finalizeStream();
}
