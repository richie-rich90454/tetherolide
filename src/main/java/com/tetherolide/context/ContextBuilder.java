package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.ModelCapabilities;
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
        ProjectAssembly project = assembleProject(request.getProjectContext(),
            request.getProjectFiles(), envelope);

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
        components.add(new ContextComponent(ContextComponent.PROJECT, project.text.toString()));
        StablePrefix prefix = new StablePrefix(components, adapter,
            applicationBudget, projectBudget);
        String prefixText = prefix.getText();
        TokenCount prefixCount = adapter.count(prefixText);
        int prefixTokens = prefixCount.getCount() > Integer.MAX_VALUE
            ? Integer.MAX_VALUE : (int) prefixCount.getCount();

        ContextBudgetPlan plan = budgetPlan(request, maxContextTokens, prefixTokens);

        Assembler assembler = new Assembler(request, envelope, activeCompactor, plan,
            prefixCount.getCount(), prefixCount.isExact(), project);

        assembler.addSummary();

        assembler.addRetrieved();

        assembler.addHistory();
        // A provider-reported total is authoritative even when it exceeds the budget.
        long used = assembler.used;
        boolean exact = assembler.exact;
        if (request.getKnownPromptTokens() >= 0) {
            used = request.getKnownPromptTokens();
            exact = true;
        }

        CachePlan cachePlan = planCache(prefix, prefixCount.getCount(), request.getModel());
        this.lastCachePlan = cachePlan;
        return new ContextSnapshot(prefixText, assembler.selected, prefixCount.getCount(), used,
            assembler.dropped, exact, assembler.includedSummary, assembler.retrievedCount,
            cachePlan, assembler.project.fileSources, assembler.project.duplicateFiles,
            assembler.project.warnings, assembler.project.untrustedBlocks);
    }

    private ProjectAssembly assembleProject(String rawProject, List<FileContext> projectFiles,
            boolean envelope) {
        ProjectAssembly project = new ProjectAssembly();
        if (rawProject.length() > 0) {
            UntrustedContent.addWarnings(project.warnings, heuristic.scan(rawProject),
                "project-context");
            if (envelope) {
                project.text.append(new UntrustedContent(rawProject, "project-context").render());
                project.untrustedBlocks++;
            } else {
                project.text.append(rawProject);
            }
        }
        if (projectFiles == null || projectFiles.size() == 0) {
            return project;
        }
        StringBuilder fromFiles = new StringBuilder();
        for (int index = 0; index < projectFiles.size(); index++) {
            FileContext file = projectFiles.get(index);
            if (file == null) {
                continue;
            }
            if (!project.fileIdentities.add(file.identity())) {
                project.duplicateFiles++;
                continue;
            }
            project.fileSources.add(file.getPath());
            if (fromFiles.length() > 0) {
                fromFiles.append('\n');
            }
            fromFiles.append(file.getPath()).append('\n');
            String source = "file:" + file.getPath();
            UntrustedContent.addWarnings(project.warnings,
                heuristic.scan(file.getContent()), source);
            if (envelope) {
                fromFiles.append(new UntrustedContent(file.getContent(), source).render());
                project.untrustedBlocks++;
            } else {
                fromFiles.append(file.getContent());
            }
        }
        if (fromFiles.length() > 0) {
            if (project.text.length() > 0) {
                project.text.append('\n');
            }
            project.text.append(fromFiles);
        }
        return project;
    }

    private ContextBudgetPlan budgetPlan(ContextRequest request, int maxContextTokens,
            int prefixTokens) {
        if (request.getProfile() == null) {
            return ContextBudgetPlan.legacy(maxContextTokens, prefixTokens);
        }
        return ContextBudgetPlan.forProfile(maxContextTokens, prefixTokens,
            request.getProfile(), request.getModel());
    }

    private static final class ProjectAssembly {

        final StringBuilder text = new StringBuilder();
        final ArrayList<String> fileSources = new ArrayList<String>();
        final Set<String> fileIdentities = new HashSet<String>();
        final ArrayList<String> warnings = new ArrayList<String>();
        int duplicateFiles;
        int untrustedBlocks;
    }

    /** Mutable selection state shared by the summary, retrieved and history phases. */
    private final class Assembler {

        private final ContextRequest request;
        private final boolean envelope;
        private final ToolOutputCompactor activeCompactor;
        private final ContextBudgetPlan plan;
        private final ProjectAssembly project;
        private final ArrayList<String> selected = new ArrayList<String>();
        private final Set<String> seen = new HashSet<String>();
        private long used;
        private long retrievedUsed;
        private long historyUsed;
        private boolean exact;
        private int dropped;
        private int retrievedCount;
        private String includedSummary = "";

        Assembler(ContextRequest requestValue, boolean envelopeValue,
                ToolOutputCompactor compactorValue, ContextBudgetPlan planValue,
                long prefixTokens, boolean prefixExact, ProjectAssembly projectValue) {
            this.request = requestValue;
            this.envelope = envelopeValue;
            this.activeCompactor = compactorValue;
            this.plan = planValue;
            this.project = projectValue;
            this.used = prefixTokens;
            this.exact = prefixExact;
        }

        void addSummary() {
            String summary = request.getSummary();
            if (summary == null || summary.length() == 0) {
                return;
            }
            UntrustedContent.addWarnings(project.warnings, heuristic.scan(summary), "summary");
            String renderedSummary = summary;
            if (envelope) {
                renderedSummary = new UntrustedContent(summary, "summary").render();
                project.untrustedBlocks++;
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

        void addRetrieved() {
            List<RetrievedItem> retrieved = request.getRetrieved();
            if (retrieved == null) {
                return;
            }
            for (int index = 0; index < retrieved.size(); index++) {
                addRetrievedItem(retrieved.get(index));
            }
        }

        private void addRetrievedItem(RetrievedItem item) {
            if (item == null) {
                return;
            }
            String original = item.getText();
            if (original == null || original.length() == 0) {
                return;
            }
            String role = item.getRole();
            String signature = role + ":" + Integer.toString(original.hashCode());
            String sourceId = item.getSourceId();
            String identity = "";
            if (sourceId.length() > 0) {
                identity = sourceId + "#" + Hashing.sha256Hex(original);
                if (project.fileIdentities.contains(identity)) {
                    project.duplicateFiles++;
                    dropped++;
                    return;
                }
            }
            if (seen.contains(signature)) {
                dropped++;
                return;
            }
            String source = sourceId.length() > 0 ? "retrieved:" + sourceId
                : "retrieved:" + role;
            UntrustedContent.addWarnings(project.warnings, heuristic.scan(original), source);
            String text = retrievedText(role, original, source);
            TokenCount count = adapter.count(text);
            boolean fits = used + count.getCount() <= plan.getTotalBudget();
            if (fits && plan.isSplit()) {
                fits = retrievedUsed + count.getCount() <= plan.getRetrievedBudget();
            }
            if (!fits) {
                dropped++;
                return;
            }
            seen.add(signature);
            if (identity.length() > 0) {
                project.fileIdentities.add(identity);
                project.fileSources.add(sourceId);
            }
            selected.add(role + ": " + text);
            used += count.getCount();
            retrievedUsed += count.getCount();
            retrievedCount++;
            if (!count.isExact()) {
                exact = false;
            }
        }

        private String retrievedText(String role, String original, String source) {
            if (isToolRole(role)) {
                String text = activeCompactor.compact(original, plan.getToolOutputBudget());
                if (envelope) {
                    project.untrustedBlocks++;
                }
                return text;
            }
            if (envelope) {
                project.untrustedBlocks++;
                return new UntrustedContent(original, source).render();
            }
            return original;
        }

        void addHistory() {
            ArrayList<String> historyPart = new ArrayList<String>();
            List<ChatMessage> history = request.getHistory();
            if (history != null) {
                for (int index = history.size() - 1; index >= 0; index--) {
                    addHistoryMessage(history, index, historyPart);
                }
            }
            // The last history turn is the current input, so keep the window chronological.
            Collections.reverse(historyPart);
            selected.addAll(historyPart);
        }

        private void addHistoryMessage(List<ChatMessage> history, int index,
                ArrayList<String> historyPart) {
            ChatMessage message = history.get(index);
            if (message == null) {
                return;
            }
            String original = message.getText();
            if (original == null || original.length() == 0) {
                return;
            }
            String role = message.getRole();
            String signature = role + ":" + Integer.toString(original.hashCode());
            if (seen.contains(signature)) {
                dropped++;
                return;
            }
            boolean currentInput = index == history.size() - 1
                && "user".equalsIgnoreCase(role);
            if (!currentInput) {
                UntrustedContent.addWarnings(project.warnings, heuristic.scan(original),
                    "history:" + role);
            }
            String text;
            if (isToolRole(role)) {
                text = activeCompactor.compact(original, plan.getToolOutputBudget());
                if (envelope) {
                    project.untrustedBlocks++;
                }
            } else if (envelope && !currentInput) {
                text = new UntrustedContent(original, "history:" + role).render();
                project.untrustedBlocks++;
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
                return;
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
        CachingSupport caching = cachingSupport(model);
        collectChangedComponents(prefix, changed, reasons);
        long cacheRead = reusablePrefixTokens(prefix, prefixTokens, caching, reasons);
        this.previousPrefixSignature = prefix.getSignature();
        this.previousPrefixTokens = prefixTokens;
        this.previousComponentSignatures =
            new TreeMap<String, String>(prefix.getComponentSignatures());
        return new CachePlan(prefix.getSignature(), changed, reasons, cacheRead,
            cacheRead, false);
    }

    private static CachingSupport cachingSupport(ModelDescriptor model) {
        return new CachingSupport(model);
    }

    private void collectChangedComponents(StablePrefix prefix, ArrayList<String> changed,
                                          ArrayList<String> reasons) {
        Map<String, String> current = prefix.getComponentSignatures();
        if (previousPrefixSignature == null) {
            changed.addAll(prefix.getComponentNames());
            reasons.add("first snapshot: no previous prefix signature");
            return;
        }
        if (previousPrefixSignature.equals(prefix.getSignature())) {
            reasons.add("prefix unchanged: every component is reusable");
            return;
        }
        Map<String, String> previous = previousComponentSignatures == null
            ? new TreeMap<String, String>() : previousComponentSignatures;
        collectAddedOrChanged(current, previous, changed, reasons);
        collectRemoved(current, previous, changed, reasons);
        if (changed.size() == 0) {
            reasons.add("prefix signature changed");
        }
    }

    private static void collectAddedOrChanged(Map<String, String> current,
                                              Map<String, String> previous,
                                              ArrayList<String> changed,
                                              ArrayList<String> reasons) {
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
    }

    private static void collectRemoved(Map<String, String> current,
                                       Map<String, String> previous,
                                       ArrayList<String> changed,
                                       ArrayList<String> reasons) {
        for (String name : previous.keySet()) {
            if (!current.containsKey(name)) {
                changed.add(name);
                reasons.add("component " + name + " removed");
            }
        }
    }

    private long reusablePrefixTokens(StablePrefix prefix, long prefixTokens,
                                      CachingSupport caching, ArrayList<String> reasons) {
        if (caching.known && !caching.supported) {
            reasons.add("model capabilities report no prompt caching");
            return 0L;
        }
        if (previousPrefixSignature != null
                && previousPrefixSignature.equals(prefix.getSignature())) {
            return Math.min(previousPrefixTokens, prefixTokens);
        }
        return 0L;
    }

    private static final class CachingSupport {

        private final boolean known;
        private final boolean supported;

        CachingSupport(ModelDescriptor model) {
            ModelCapabilities capabilities = model == null ? null : model.getCapabilities();
            this.known = capabilities != null && capabilities.isPromptCachingKnown();
            this.supported = !this.known || capabilities.isPromptCaching();
        }
    }
}
