package com.tetherolide.ui.models;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.ProviderHealth;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.Ui;
import java.util.ArrayList;
import java.util.UUID;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/**
 * Renders the selected model's details and the side-by-side capability comparison
 * for the Models view.
 */
final class ModelDetailsPanel {

    private final ModelsView view;

    ModelDetailsPanel(ModelsView viewValue) {
        this.view = viewValue;
    }

    void showDetail(ModelDescriptor model) {
        view.detailArea.getChildren().clear();
        if (model == null) {
            view.detailArea.getChildren().add(new EmptyState("models", "No model selected",
                "Select a model from the catalog to inspect its capabilities."));
            return;
        }
        appendModelRows(model);
        appendCapabilityRows(model.getCapabilities());
        Label metadata = Ui.muted("Metadata: " + view.text(model.getMetadataJson()));
        metadata.setWrapText(true);
        view.detailArea.getChildren().add(metadata);
    }

    private void appendModelRows(ModelDescriptor model) {
        view.detailArea.getChildren().add(value("Identifier", view.text(model.getId())));
        view.detailArea.getChildren().add(value("Display name", view.text(model.getDisplayName())));
        view.detailArea.getChildren().add(value("Provider", view.text(model.getProviderId())));
        view.detailArea.getChildren().add(value("Context window",
            Long.toString(model.getContextWindow())));
        view.detailArea.getChildren().add(value("Input modalities",
            view.text(model.getInputModalities())));
        view.detailArea.getChildren().add(value("Output modalities",
            view.text(model.getOutputModalities())));
        view.detailArea.getChildren().add(value("Tokenizer", view.text(model.getTokenizerId())));
        view.detailArea.getChildren().add(value("Cache behavior",
            view.text(model.getCacheBehavior())));
        view.detailArea.getChildren().add(value("Input price / million",
            view.text(model.getInputPricePerMillion())));
        view.detailArea.getChildren().add(value("Output price / million",
            view.text(model.getOutputPricePerMillion())));
        view.detailArea.getChildren().add(value("Pricing currency",
            view.text(model.getPricingCurrency())));
        view.detailArea.getChildren().add(value("Availability",
            view.text(model.getAvailabilityStatus())));
        view.detailArea.getChildren().add(value("Provider health",
            ModelsView.healthLabel(view.healthFor(model))));
        ProviderAccount owner = view.accountFor(model);
        view.detailArea.getChildren().add(value("Account last error",
            ModelsView.lastErrorLabel(owner)));
        view.detailArea.getChildren().add(value("Account last success",
            ModelsView.lastSuccessLabel(owner)));
        view.detailArea.getChildren().add(value("Account quota note",
            ModelsView.quotaLabel(owner)));
        view.detailArea.getChildren().add(value("Account auth", ModelsView.authLabel(owner)));
    }

    private void appendCapabilityRows(ModelCapabilities capabilities) {
        view.detailArea.getChildren().add(value("Capability summary",
            ModelsView.capabilitySummary(capabilities)));
        view.detailArea.getChildren().add(value("Streaming", reported(capabilities.isStreaming(),
            capabilities.isStreamingKnown())));
        view.detailArea.getChildren().add(value("Tools", reported(capabilities.isTools(),
            capabilities.isToolsKnown())));
        view.detailArea.getChildren().add(value("Structured output",
            reported(capabilities.isStructuredOutput(), capabilities.isStructuredOutputKnown())));
        view.detailArea.getChildren().add(value("Reasoning", reported(capabilities.isReasoning(),
            capabilities.isReasoningKnown())));
        view.detailArea.getChildren().add(value("Vision", reported(capabilities.isVision(),
            capabilities.isVisionKnown())));
        view.detailArea.getChildren().add(value("Prompt caching",
            reported(capabilities.isPromptCaching(), capabilities.isPromptCachingKnown())));
        view.detailArea.getChildren().add(value("Audio", reported(capabilities.isAudio(),
            capabilities.isAudioKnown())));
        view.detailArea.getChildren().add(value("Video", reported(capabilities.isVideo(),
            capabilities.isVideoKnown())));
        view.detailArea.getChildren().add(value("Document", reported(capabilities.isDocument(),
            capabilities.isDocumentKnown())));
    }

    private void addCapabilityDifferences(ArrayList<String> differences,
            ModelCapabilities leftCaps, ModelCapabilities rightCaps) {
        addDifference(differences, "Streaming",
            reported(leftCaps.isStreaming(), leftCaps.isStreamingKnown()),
            reported(rightCaps.isStreaming(), rightCaps.isStreamingKnown()));
        addDifference(differences, "Tools",
            reported(leftCaps.isTools(), leftCaps.isToolsKnown()),
            reported(rightCaps.isTools(), rightCaps.isToolsKnown()));
        addDifference(differences, "Structured output",
            reported(leftCaps.isStructuredOutput(), leftCaps.isStructuredOutputKnown()),
            reported(rightCaps.isStructuredOutput(), rightCaps.isStructuredOutputKnown()));
        addDifference(differences, "Reasoning",
            reported(leftCaps.isReasoning(), leftCaps.isReasoningKnown()),
            reported(rightCaps.isReasoning(), rightCaps.isReasoningKnown()));
        addDifference(differences, "Vision",
            reported(leftCaps.isVision(), leftCaps.isVisionKnown()),
            reported(rightCaps.isVision(), rightCaps.isVisionKnown()));
        addDifference(differences, "Prompt caching",
            reported(leftCaps.isPromptCaching(), leftCaps.isPromptCachingKnown()),
            reported(rightCaps.isPromptCaching(), rightCaps.isPromptCachingKnown()));
        addDifference(differences, "Audio",
            reported(leftCaps.isAudio(), leftCaps.isAudioKnown()),
            reported(rightCaps.isAudio(), rightCaps.isAudioKnown()));
        addDifference(differences, "Video",
            reported(leftCaps.isVideo(), leftCaps.isVideoKnown()),
            reported(rightCaps.isVideo(), rightCaps.isVideoKnown()));
        addDifference(differences, "Document",
            reported(leftCaps.isDocument(), leftCaps.isDocumentKnown()),
            reported(rightCaps.isDocument(), rightCaps.isDocumentKnown()));
    }

    void updateComparison() {
        view.comparisonArea.getChildren().clear();
        String leftValue = view.leftChoice.getValue();
        String rightValue = view.rightChoice.getValue();
        if (leftValue == null || rightValue == null) {
            view.comparisonArea.getChildren().add(Ui.muted("Select two models to compare."));
            return;
        }
        ModelDescriptor left = view.byLabel.get(leftValue);
        ModelDescriptor right = view.byLabel.get(rightValue);
        if (left == null || right == null) {
            view.comparisonArea.getChildren().add(Ui.muted(
                "The selected models are no longer available in the catalog."));
            return;
        }
        ArrayList<String> differences = new ArrayList<String>();
        addDifference(differences, "Provider", left.getProviderId(), right.getProviderId());
        addDifference(differences, "Context window",
            Long.toString(left.getContextWindow()), Long.toString(right.getContextWindow()));
        ModelCapabilities leftCaps = left.getCapabilities();
        ModelCapabilities rightCaps = right.getCapabilities();
        addCapabilityDifferences(differences, leftCaps, rightCaps);
        addDifference(differences, "Input modalities", view.text(left.getInputModalities()),
            view.text(right.getInputModalities()));
        addDifference(differences, "Output modalities", view.text(left.getOutputModalities()),
            view.text(right.getOutputModalities()));
        addDifference(differences, "Input price / million",
            view.text(left.getInputPricePerMillion()),
            view.text(right.getInputPricePerMillion()));
        if (differences.size() == 0) {
            view.comparisonArea.getChildren().add(
                Ui.muted("No reported differences between these models."));
            return;
        }
        for (int index = 0; index < differences.size(); index++) {
            Label row = new Label(differences.get(index));
            row.getStyleClass().add("list-title");
            row.setWrapText(true);
            view.comparisonArea.getChildren().add(row);
        }
    }

    private void addDifference(ArrayList<String> target, String name, String left, String right) {
        if (!left.equals(right)) {
            target.add(name + ": " + left + " vs " + right);
        }
    }

    private String reported(boolean value, Boolean known) {
        // why: boxed so a missing value stays distinct while the pair counts as one flag.
        return Boolean.TRUE.equals(known) ? (value ? "yes" : "no") : "unknown";
    }

    private HBox value(String name, String content) {
        Label key = new Label(name + ":");
        key.getStyleClass().add("list-subtitle");
        Label body = new Label(content);
        body.getStyleClass().add("list-title");
        body.setWrapText(true);
        HBox.setHgrow(body, Priority.ALWAYS);
        return new HBox(10, key, body);
    }
}
