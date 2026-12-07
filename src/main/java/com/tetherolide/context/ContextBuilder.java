package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.token.TokenCount;
import com.tetherolide.token.TokenEstimator;
import com.tetherolide.token.adapters.TokenizerAdapter;
import com.tetherolide.token.adapters.TokenizerRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Builds requests with a deterministic stable prefix so provider-side prompt caches
 * remain eligible. History is selected newest-first, deduplicated by hash, and cut
 * at a token budget in O(k) time where k is the number of selected messages.
 *
 * <p>The stable prefix is split into named components (system, application,
 * workspace, tools, project) and canonically serialized. Application instructions
 * and project context have their own budgets and are never summarized. Long tool
 * results are compacted before they are charged against the budget. The cache plan
 * exposed on the returned snapshot explains which prefix components changed since
 * the previous build.</p>
 *
 * <p>Non-application-authored text can be wrapped in an {@link UntrustedContent}
 * envelope on the full assembly path, and every untrusted block is scanned by
 * {@link InjectionHeuristic}. Warnings are reported on the snapshot as a
 * mitigation signal; they never change permissions or trigger tool execution.
 * The legacy overloads keep their exact bytes and only report the warnings.</p>
 */
public class ContextBuilder {

    /** Application instructions may use up to this fraction of the context budget. */
    public static final int APPLICATION_BUDGET_DIVISOR = 2;
    /** Project context may use up to this fraction of the context budget. */
    public static final int PROJECT_BUDGET_DIVISOR = 4;

    private final TokenizerAdapter adapter;
    private final ToolOutputCompactor compactor;
    private final InjectionHeuristic heuristic;
    private String previousPrefixSignature;
    private long previousPrefixTokens;
    private Map<String, String> previousComponentSignatures;
    private CachePlan lastCachePlan;

    public ContextBuilder() {
        this.adapter = new TokenEstimator();
        this.compactor = new ToolOutputCompactor(this.adapter);
        this.heuristic = new InjectionHeuristic();
        this.lastCachePlan = CachePlan.empty();
    }

    public ContextBuilder(TokenizerRegistry registry, String modelFamilyHint) {
        this.adapter = registry.adapterFor(modelFamilyHint);
        this.compactor = new ToolOutputCompactor(this.adapter);
        this.heuristic = new InjectionHeuristic();
        this.lastCachePlan = CachePlan.empty();
    }

    public TokenizerAdapter adapter() {
        return adapter;
    }

    /** The cache plan produced by the most recent build. */
    public CachePlan getLastCachePlan() {
        return lastCachePlan;
    }

    public ContextSnapshot build(String systemInstruction, String workspaceInstruction,
                                 String toolsJson, List<ChatMessage> history,
                                 int maxContextTokens) {
        return build(systemInstruction, workspaceInstruction, toolsJson, history,
            maxContextTokens, -1L);
    }

    public ContextSnapshot build(String systemInstruction, String workspaceInstruction,
                                 String toolsJson, List<ChatMessage> history,
                                 int maxContextTokens, long knownPromptTokens) {
        return build(legacyRequest(systemInstruction, workspaceInstruction, toolsJson,
            null, null, history, maxContextTokens, knownPromptTokens));
    }

    public ContextSnapshot build(String systemInstruction, String workspaceInstruction,
                                 String toolsJson, String summary,
                                 List<RetrievedItem> retrieved, List<ChatMessage> history,
                                 int maxContextTokens) {
        return build(legacyRequest(systemInstruction, workspaceInstruction, toolsJson,
            summary, retrieved, history, maxContextTokens, -1L));
    }

    /** Assembles prefix, summary, retrieved hits, recent history and current input in order. */
    public ContextSnapshot build(String systemInstruction, String workspaceInstruction,
                                 String toolsJson, String summary,
                                 List<RetrievedItem> retrieved, List<ChatMessage> history,
                                 int maxContextTokens, long knownPromptTokens) {
        return build(legacyRequest(systemInstruction, workspaceInstruction, toolsJson,
            summary, retrieved, history, maxContextTokens, knownPromptTokens));
    }

    /** Full assembly path used by callers that supply profiles, models and file context. */
    public ContextSnapshot build(ContextRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("ContextRequest is required");
        }
        int maxContextTokens = request.getMaxContextTokens();
        boolean envelope = request.isUntrustedEnvelope();
        ToolOutputCompactor activeCompactor = envelope
            ? new ToolOutputCompactor(this.adapter, true) : this.compactor;
        ArrayList<String> untrustedWarnings = new ArrayList<String>();
        int untrustedBlocks = 0;

        ArrayList<String> fileSources = new ArrayList<String>();
        Set<String> fileIdentities = new HashSet<String>();
        int duplicateFiles = 0;
        StringBuilder projectText = new StringBuilder();
        String rawProject = request.getProjectContext();
        if (rawProject.length() > 0) {
            UntrustedContent.addWarnings(untrustedWarnings, heuristic.scan(rawProject),
                "project-context");
            if (envelope) {
                projectText.append(new UntrustedContent(rawProject, "project-context").render());
                untrustedBlocks++;
            } else {
                projectText.append(rawProject);
            }
        }
        List<FileContext> projectFiles = request.getProjectFiles();
        if (projectFiles != null && projectFiles.size() > 0) {
            StringBuilder fromFiles = new StringBuilder();
            for (int index = 0; index < projectFiles.size(); index++) {
                FileContext file = projectFiles.get(index);
                if (file == null) {
                    continue;
                }
                if (!fileIdentities.add(file.identity())) {
                    duplicateFiles++;
                    continue;
                }
                fileSources.add(file.getPath());
                if (fromFiles.length() > 0) {
                    fromFiles.append('\n');
                }
                fromFiles.append(file.getPath()).append('\n');
                String source = "file:" + file.getPath();
                UntrustedContent.addWarnings(untrustedWarnings,
                    heuristic.scan(file.getContent()), source);
                if (envelope) {
                    fromFiles.append(new UntrustedContent(file.getContent(), source).render());
                    untrustedBlocks++;
                } else {
                    fromFiles.append(file.getContent());
                }
            }
            if (fromFiles.length() > 0) {
                if (projectText.length() > 0) {
                    projectText.append('\n');
                }
                projectText.append(fromFiles);
            }
        }

        int applicationBudget = maxContextTokens > 0
            ? maxContextTokens / APPLICATION_BUDGET_DIVISOR : 0;
        int projectBudget = maxContextTokens > 0
            ? maxContextTokens / PROJECT_BUDGET_DIVISOR : 0;
        ArrayList<ContextComponent> components = new ArrayList<ContextComponent>();
        components.add(new ContextComponent(ContextComponent.SYSTEM,
            request.getSystemInstruction()));
        components.add(new ContextComponent(ContextComponent.APPLICATION,
            request.getApplicationInstruction()));
        components.add(new ContextComponent(ContextComponent.WORKSPACE,
            request.getWorkspaceInstruction()));
        components.add(new ContextComponent(ContextComponent.TOOLS,
            request.getToolsJson()));
        components.add(new ContextComponent(ContextComponent.PROJECT, projectText.toString()));
        StablePrefix prefix = new StablePrefix(components, adapter,
            applicationBudget, projectBudget);
        String prefixText = prefix.getText();
        TokenCount prefixCount = adapter.count(prefixText);
        int prefixTokens = prefixCount.getCount() > Integer.MAX_VALUE
            ? Integer.MAX_VALUE : (int) prefixCount.getCount();

        ContextBudgetPlan plan;
        if (request.getProfile() == null) {
            plan = ContextBudgetPlan.legacy(maxContextTokens, prefixTokens);
        } else {
            plan = ContextBudgetPlan.forProfile(maxContextTokens, prefixTokens,
                request.getProfile(), request.getModel());
        }

        ArrayList<String> selected = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        long used = prefixCount.getCount();
        long retrievedUsed = 0L;
        long historyUsed = 0L;
        boolean exact = prefixCount.isExact();
        int dropped = 0;
        String includedSummary = "";

        String summary = request.getSummary();
        if (summary != null && summary.length() > 0) {
            UntrustedContent.addWarnings(untrustedWarnings, heuristic.scan(summary), "summary");
            String renderedSummary = summary;
            if (envelope) {
                renderedSummary = new UntrustedContent(summary, "summary").render();
                untrustedBlocks++;
            }
            TokenCount count = adapter.count(renderedSummary);
            boolean fits = used + count.getCount() <= plan.getTotalBudget();
            if (fits && plan.isSplit()) {
                fits = historyUsed + count.getCount() <= plan.getHistoryBudget();
            }
            if (fits) {
                selected.add(renderedSummary);
                includedSummary = summary;
                used += count.getCount();
                historyUsed += count.getCount();
                if (!count.isExact()) {
                    exact = false;
                }
            } else {
                dropped++;
            }
        }

        int retrievedCount = 0;
        List<RetrievedItem> retrieved = request.getRetrieved();
        if (retrieved != null) {
            for (int index = 0; index < retrieved.size(); index++) {
                RetrievedItem item = retrieved.get(index);
                if (item == null) {
                    continue;
                }
                String original = item.getText();
                if (original == null || original.length() == 0) {
                    continue;
                }
                String role = item.getRole();
                String signature = role + ":" + Integer.toString(original.hashCode());
                String sourceId = item.getSourceId();
                String identity = "";
                if (sourceId.length() > 0) {
                    identity = sourceId + "#" + Hashing.sha256Hex(original);
                    if (fileIdentities.contains(identity)) {
                        duplicateFiles++;
                        dropped++;
                        continue;
                    }
                }
                if (seen.contains(signature)) {
                    dropped++;
                    continue;
                }
                String source = sourceId.length() > 0 ? "retrieved:" + sourceId
                    : "retrieved:" + role;
                UntrustedContent.addWarnings(untrustedWarnings, heuristic.scan(original), source);
                String text;
                if (isToolRole(role)) {
                    text = activeCompactor.compact(original, plan.getToolOutputBudget());
                    if (envelope) {
                        untrustedBlocks++;
                    }
                } else if (envelope) {
                    text = new UntrustedContent(original, source).render();
                    untrustedBlocks++;
                } else {
                    text = original;
                }
                TokenCount count = adapter.count(text);
                boolean fits = used + count.getCount() <= plan.getTotalBudget();
                if (fits && plan.isSplit()) {
                    fits = retrievedUsed + count.getCount() <= plan.getRetrievedBudget();
                }
                if (!fits) {
                    dropped++;
                    continue;
                }
                seen.add(signature);
                if (identity.length() > 0) {
                    fileIdentities.add(identity);
                    fileSources.add(sourceId);
                }
                selected.add(role + ": " + text);
                used += count.getCount();
                retrievedUsed += count.getCount();
                retrievedCount++;
                if (!count.isExact()) {
                    exact = false;
                }
            }
        }

        ArrayList<String> historyPart = new ArrayList<String>();
        List<ChatMessage> history = request.getHistory();
        if (history != null) {
            for (int index = history.size() - 1; index >= 0; index--) {
                ChatMessage message = history.get(index);
                if (message == null) {
                    continue;
                }
                String original = message.getText();
                if (original == null || original.length() == 0) {
                    continue;
                }
                String role = message.getRole();
                String signature = role + ":" + Integer.toString(original.hashCode());
                if (seen.contains(signature)) {
                    dropped++;
                    continue;
                }
                boolean currentInput = index == history.size() - 1
                    && "user".equalsIgnoreCase(role);
                if (!currentInput) {
                    UntrustedContent.addWarnings(untrustedWarnings, heuristic.scan(original),
                        "history:" + role);
                }
                String text;
                if (isToolRole(role)) {
                    text = activeCompactor.compact(original, plan.getToolOutputBudget());
                    if (envelope) {
                        untrustedBlocks++;
                    }
                } else if (envelope && !currentInput) {
                    text = new UntrustedContent(original, "history:" + role).render();
                    untrustedBlocks++;
                } else {
                    text = original;
                }
                TokenCount count = adapter.count(text);
                boolean fits = used + count.getCount() <= plan.getTotalBudget();
                if (fits && plan.isSplit()) {
                    fits = historyUsed + count.getCount() <= plan.getHistoryBudget();
                }
                if (!fits) {
                    dropped++;
                    continue;
                }
                seen.add(signature);
                historyPart.add(role + ": " + text);
                used += count.getCount();
                historyUsed += count.getCount();
                if (!count.isExact()) {
                    exact = false;
                }
            }
        }
        // The last history turn is the current input, so keep the window chronological.
        Collections.reverse(historyPart);
        selected.addAll(historyPart);
        // A provider-reported total is authoritative even when it exceeds the budget.
        if (request.getKnownPromptTokens() >= 0) {
            used = request.getKnownPromptTokens();
            exact = true;
        }

        CachePlan cachePlan = planCache(prefix, prefixCount.getCount(), request.getModel());
        this.lastCachePlan = cachePlan;
        return new ContextSnapshot(prefixText, selected, prefixCount.getCount(), used, dropped,
            exact, includedSummary, retrievedCount, cachePlan, fileSources, duplicateFiles,
            untrustedWarnings, untrustedBlocks);
    }

    private ContextRequest legacyRequest(String systemInstruction, String workspaceInstruction,
                                         String toolsJson, String summary,
                                         List<RetrievedItem> retrieved,
                                         List<ChatMessage> history, int maxContextTokens,
                                         long knownPromptTokens) {
        ContextRequest request = new ContextRequest();
        request.setSystemInstruction(systemInstruction);
        request.setWorkspaceInstruction(workspaceInstruction);
        request.setToolsJson(toolsJson);
        request.setSummary(summary);
        request.setRetrieved(retrieved);
        request.setHistory(history);
        request.setMaxContextTokens(maxContextTokens);
        request.setKnownPromptTokens(knownPromptTokens);
        // Legacy overloads keep their exact bytes; the full path opts into envelopes.
        request.setUntrustedEnvelope(false);
        return request;
    }

    private static boolean isToolRole(String role) {
        return role != null && ("tool".equalsIgnoreCase(role)
            || "function".equalsIgnoreCase(role));
    }

    private CachePlan planCache(StablePrefix prefix, long prefixTokens, ModelDescriptor model) {
        ArrayList<String> changed = new ArrayList<String>();
        ArrayList<String> reasons = new ArrayList<String>();
        boolean cachingSupported = true;
        boolean cachingKnown = false;
        if (model != null && model.getCapabilities() != null
                && model.getCapabilities().isPromptCachingKnown()) {
            cachingKnown = true;
            cachingSupported = model.getCapabilities().isPromptCaching();
        }
        Map<String, String> current = prefix.getComponentSignatures();
        if (previousPrefixSignature == null) {
            changed.addAll(prefix.getComponentNames());
            reasons.add("first snapshot: no previous prefix signature");
        } else if (previousPrefixSignature.equals(prefix.getSignature())) {
            reasons.add("prefix unchanged: every component is reusable");
        } else {
            Map<String, String> previous = previousComponentSignatures == null
                ? new TreeMap<String, String>() : previousComponentSignatures;
            for (Map.Entry<String, String> entry : current.entrySet()) {
                String oldHash = previous.get(entry.getKey());
                if (oldHash == null) {
                    changed.add(entry.getKey());
                    reasons.add("component " + entry.getKey() + " added");
                } else if (!oldHash.equals(entry.getValue())) {
                    changed.add(entry.getKey());
                    reasons.add("component " + entry.getKey() + " changed");
                }
            }
            for (String name : previous.keySet()) {
                if (!current.containsKey(name)) {
                    changed.add(name);
                    reasons.add("component " + name + " removed");
                }
            }
            if (changed.size() == 0) {
                reasons.add("prefix signature changed");
            }
        }
        long cacheRead = 0L;
        if (cachingKnown && !cachingSupported) {
            reasons.add("model capabilities report no prompt caching");
        } else if (previousPrefixSignature != null
                && previousPrefixSignature.equals(prefix.getSignature())) {
            cacheRead = Math.min(previousPrefixTokens, prefixTokens);
        }
        this.previousPrefixSignature = prefix.getSignature();
        this.previousPrefixTokens = prefixTokens;
        this.previousComponentSignatures = new TreeMap<String, String>(current);
        return new CachePlan(prefix.getSignature(), changed, reasons, cacheRead,
            cacheRead, false);
    }
}
