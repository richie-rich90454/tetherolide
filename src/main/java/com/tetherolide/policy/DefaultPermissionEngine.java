package com.tetherolide.policy;

import java.nio.file.InvalidPathException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Risk-based policy evaluation with deny precedence and an audit trail.
 *
 * <p>Missing request dimensions are wildcards for matching, but they never
 * bypass the credential, workspace-escape or declared-resource checks: an
 * unknown estimate is not treated as zero, and a wildcard MCP rule is not
 * treated as explicit trust.</p>
 */
public final class DefaultPermissionEngine implements PermissionEngine {

    private static final String[] CREDENTIAL_MARKERS = {
        ".ssh", "id_rsa", "id_ed25519", "credentials", ".aws", ".npmrc", ".netrc",
        "git-credentials", "private_key", ".env", "secret_key", "api_key", "password"
    };

    /** Default declared-resource bounds; a request above one is escalated to ASK. */
    static final long DEFAULT_MAX_ESTIMATED_TOKENS = 2000000L;
    static final long DEFAULT_MAX_ESTIMATED_BYTES = 512L * 1024L * 1024L;
    static final int DEFAULT_MAX_PROCESS_COUNT = 64;

    /** In-memory audit keeps only recent entries when no durable log is configured. */
    static final int MAX_MEMORY_AUDIT = 1024;

    /** Upper bound on stored rules so a misbehaving caller cannot grow policy without limit. */
    public static final int MAX_RULES = 256;

    /** Upper bound on the rules shown by the management view. */
    public static final int MAX_VIEW_RULES = 200;

    private final List<PermissionRule> rules;
    private final List<PermissionRule> defaultRules;
    private final List<UUID> defaultRuleIds;
    private final AuditLog auditLog;
    private final List<String> memoryAudit;

    public DefaultPermissionEngine() {
        this(null);
    }

    public DefaultPermissionEngine(AuditLog auditLogValue) {
        this.rules = new CopyOnWriteArrayList<PermissionRule>();
        this.defaultRules = new ArrayList<PermissionRule>();
        this.defaultRuleIds = new ArrayList<UUID>();
        this.auditLog = auditLogValue;
        this.memoryAudit = new ArrayList<String>();
        installDefaultRules();
    }

    public void addRule(PermissionRule rule) {
        if (rule != null) {
            this.rules.add(rule);
        }
    }

    /**
     * Drops configurable rules but keeps built-in deny defaults, so no caller can
     * remove the credential, workspace or MCP protections through this path.
     */
    public void clearRules() {
        for (int index = this.rules.size() - 1; index >= 0; index--) {
            PermissionRule rule = this.rules.get(index);
            boolean protectedDeny = isDefaultRule(rule)
                    && rule.getEffect() == PermissionOutcome.DENY;
            if (!protectedDeny) {
                this.rules.remove(index);
            }
        }
    }

    public List<String> auditTrail() {
        synchronized (this.memoryAudit) {
            return new ArrayList<String>(this.memoryAudit);
        }
    }

    /** Most recent audit entries, oldest first, bounded by {@link #MAX_MEMORY_AUDIT}. */
    public List<String> recentAudit(int limit) {
        if (limit <= 0) {
            return new ArrayList<String>();
        }
        int wanted = Math.min(limit, MAX_MEMORY_AUDIT);
        synchronized (this.memoryAudit) {
            int start = Math.max(0, this.memoryAudit.size() - wanted);
            return new ArrayList<String>(this.memoryAudit.subList(start, this.memoryAudit.size()));
        }
    }

    /**
     * Read-only snapshot of the active rules, deny first then by priority, bounded by
     * {@link #MAX_VIEW_RULES}. Each element is a copy.
     */
    public List<PermissionRule> getActiveRules() {
        List<PermissionRule> ordered = new ArrayList<PermissionRule>();
        for (int index = 0; index < this.rules.size(); index++) {
            ordered.add(this.rules.get(index).copy());
        }
        Collections.sort(ordered, new RuleOrder());
        if (ordered.size() > MAX_VIEW_RULES) {
            return new ArrayList<PermissionRule>(ordered.subList(0, MAX_VIEW_RULES));
        }
        return ordered;
    }

    /** Copies of the rules added at runtime, excluding every built-in default. */
    public List<PermissionRule> getUserRules() {
        List<PermissionRule> result = new ArrayList<PermissionRule>();
        for (int index = 0; index < this.rules.size(); index++) {
            PermissionRule rule = this.rules.get(index);
            if (!isDefaultRule(rule)) {
                result.add(rule.copy());
            }
        }
        return result;
    }

    /** True for a rule installed by the engine; built-in rules are never removable. */
    public boolean isBuiltInRule(PermissionRule rule) {
        return rule != null && isDefaultRule(rule);
    }

    /**
     * Validates and adds a user rule. Returns null on success or a readable problem.
     * Built-in deny protections are unaffected because they are evaluated before any rule.
     */
    public String addUserRule(PermissionRule rule) {
        String problem = validateRule(rule);
        if (problem != null) {
            return problem;
        }
        if (this.rules.size() >= MAX_RULES) {
            return "The rule limit of " + MAX_RULES + " is reached; remove a rule first.";
        }
        this.rules.add(rule.copy());
        return null; // why: null means the rule was accepted
    }

    /**
     * Removes a user rule. Returns null on success or a readable problem. Built-in rules,
     * including every deny default, are refused.
     */
    public String removeUserRule(UUID id) {
        PermissionRule target = findRule(id);
        if (target == null) {
            return "That rule is no longer present.";
        }
        if (isDefaultRule(target)) {
            return "Built-in rules cannot be removed; use Reset to defaults instead.";
        }
        this.rules.remove(target);
        return null; // why: null means the rule was removed
    }

    /** Restores the built-in rules and drops every user rule. */
    public void resetToDefaults() {
        this.rules.clear();
        for (int index = 0; index < this.defaultRules.size(); index++) {
            this.rules.add(this.defaultRules.get(index).copy());
        }
    }

    /** Replaces all user rules with valid copies of the supplied ones; returns how many were kept. */
    public int replaceUserRules(List<PermissionRule> userRules) {
        removeUserRules();
        if (userRules == null) {
            return 0;
        }
        int added = 0;
        for (int index = 0; index < userRules.size(); index++) {
            PermissionRule rule = userRules.get(index);
            if (validateRule(rule) == null && this.rules.size() < MAX_RULES) {
                this.rules.add(rule.copy());
                added++;
            }
        }
        return added;
    }

    private void removeUserRules() {
        for (int index = this.rules.size() - 1; index >= 0; index--) {
            if (!isDefaultRule(this.rules.get(index))) {
                this.rules.remove(index);
            }
        }
    }

    private PermissionRule findRule(UUID id) {
        if (id == null) {
            return null; // why: an absent id matches no rule
        }
        for (int index = 0; index < this.rules.size(); index++) {
            PermissionRule rule = this.rules.get(index);
            if (id.equals(rule.getId())) {
                return rule;
            }
        }
        return null; // why: no rule matches the id
    }

    private boolean isDefaultRule(PermissionRule rule) {
        return rule != null && this.defaultRuleIds.contains(rule.getId());
    }

    /** Returns the first problem with a rule, or null when it is safe to store. */
    public String validateRule(PermissionRule rule) {
        if (rule == null) {
            return "A rule is required.";
        }
        if (rule.getEffect() == null) {
            return "Choose an effect: allow, ask or deny.";
        }
        if (!hasExplicitDimension(rule)) {
            return "Set at least one tool, operation, path, command, file type or MCP field.";
        }
        if (rule.getPriority() < -1000 || rule.getPriority() > 1000) {
            return "Priority must be between -1000 and 1000.";
        }
        if (!validBounds(rule)) {
            return "Resource limits must be -1 (unset) or a non-negative number.";
        }
        String path = text(rule.getPathPattern());
        if (path.indexOf("..") >= 0) {
            return "Path patterns cannot contain '..'.";
        }
        if (rule.getEffect() != PermissionOutcome.DENY && mentionsCredential(path)) {
            return "Only deny rules may target credential paths.";
        }
        return null; // why: null means the rule is valid
    }

    private boolean hasExplicitDimension(PermissionRule rule) {
        if (lengthIfExplicit(rule.getWorkspace()) > 0 || lengthIfExplicit(rule.getProject()) > 0
                || lengthIfExplicit(rule.getTool()) > 0 || lengthIfExplicit(rule.getOperation()) > 0
                || lengthIfExplicit(rule.getPathPattern()) > 0
                || lengthIfExplicit(rule.getFileType()) > 0
                || lengthIfExplicit(rule.getCommandPattern()) > 0
                || lengthIfExplicit(rule.getMcpServer()) > 0
                || lengthIfExplicit(rule.getMcpTool()) > 0) {
            return true;
        }
        return hasResourceBounds(rule);
    }

    private boolean validBounds(PermissionRule rule) {
        return rule.getMaxEstimatedTokens() >= PermissionRule.NO_LIMIT
                && rule.getMaxEstimatedBytes() >= PermissionRule.NO_LIMIT
                && rule.getMaxProcessCount() >= PermissionRule.NO_PROCESS_LIMIT;
    }

    public PermissionDecision evaluate(PermissionRequest request) {
        if (request == null) {
            return new PermissionDecision(PermissionOutcome.DENY, "deny: no request was supplied");
        }
        PermissionDecision decision = decide(request);
        if (request.isUntrustedContent()) {
            // Mark provenance in the decision, which is what the audit log records.
            return new PermissionDecision(decision.getOutcome(),
                    decision.getReason() + " [untrusted-content origin]");
        }
        return decision;
    }

    private PermissionDecision decide(PermissionRequest request) {
        String tool = text(request.getTool());
        String operation = normalizeOperation(text(request.getOperation()).toLowerCase(Locale.ROOT));
        String path = text(request.getPath());
        String command = text(request.getCommand());
        String network = text(request.getNetworkDestination());

        PermissionDecision denial = boundaryDenial(request, tool, operation, path, command, network);
        if (denial != null) {
            return denial;
        }
        PermissionDecision decision = ruleDecision(request, tool, operation, path, command);
        decision = applyResourceLimit(request, tool, operation, path, command, decision);
        return applyUntrustedContent(request, operation, decision);
    }

    private PermissionDecision boundaryDenial(PermissionRequest request, String tool,
            String operation, String path, String command, String network) {
        if (mentionsCredential(path) || mentionsCredential(command)
                || mentionsCredential(network) || mentionsCredential(tool)
                || mentionsCredential(text(request.getProject()))
                || mentionsCredential(text(request.getFileType()))
                || mentionsCredential(text(request.getMcpServer()))
                || mentionsCredential(text(request.getMcpTool()))) {
            return new PermissionDecision(PermissionOutcome.DENY,
                    "deny: credential access is never allowed");
        }
        if (request.isOutsideWorkspace() || !insideWorkspace(request, path)) {
            return new PermissionDecision(PermissionOutcome.DENY,
                    "deny: target is outside the authorized workspace or escapes it");
        }
        if (isMcpRequest(request, tool)
                && !hasExplicitMcpAllow(request, tool, operation, path, command)) {
            return new PermissionDecision(PermissionOutcome.DENY,
                    "deny: untrusted MCP tool has no explicit allow rule");
        }
        return null; // why: null means no untrusted-tool override applies
    }

    private PermissionDecision ruleDecision(PermissionRequest request, String tool,
            String operation, String path, String command) {
        RuleMatch match = bestMatch(request, tool, operation, path, command);
        PermissionOutcome outcome;
        String reason;
        if (match.denyRule != null) {
            outcome = PermissionOutcome.DENY;
            reason = "deny: rule " + match.denyRule.getId() + " blocks operation '" + operation + "'";
        } else if (match.bestRule != null) {
            outcome = match.bestRule.getEffect();
            reason = describe(match.bestRule, operation);
        } else {
            outcome = PermissionOutcome.ASK;
            reason = "ask: no rule matches operation '" + operation + "'";
        }

        if (request.isDestructive() && outcome != PermissionOutcome.DENY) {
            outcome = PermissionOutcome.ASK;
            reason = "ask: destructive operations always require explicit approval";
        }
        if (isPolicyChange(operation, path) && outcome != PermissionOutcome.DENY) {
            outcome = PermissionOutcome.ASK;
            reason = "ask: changing security policies requires explicit user approval";
        }
        if (outcome == PermissionOutcome.ALLOW && command.length() > 0
                && PathGuard.hasShellRisk(command)) {
            outcome = PermissionOutcome.ASK;
            reason = "ask: command contains shell metacharacters or suspicious arguments";
        }
        return new PermissionDecision(outcome, reason);
    }

    private PermissionDecision applyResourceLimit(PermissionRequest request, String tool,
            String operation, String path, String command, PermissionDecision decision) {
        PermissionOutcome outcome = decision.getOutcome();
        String reason = decision.getReason();
        PermissionRule resourceRule = resourceLimitRule(request, tool, operation, path, command);
        if (resourceRule != null) {
            if (resourceRule.getEffect() == PermissionOutcome.DENY) {
                // A resource deny keeps the same precedence as every other deny rule.
                outcome = PermissionOutcome.DENY;
                reason = resourceReason("deny", resourceRule, request);
            } else if (resourceRule.getEffect() == PermissionOutcome.ASK
                    && outcome != PermissionOutcome.DENY) {
                outcome = PermissionOutcome.ASK;
                reason = resourceReason("ask", resourceRule, request);
            }
        }
        return new PermissionDecision(outcome, reason);
    }

    private PermissionDecision applyUntrustedContent(PermissionRequest request, String operation,
            PermissionDecision decision) {
        if (request.isUntrustedContent() && decision.getOutcome() != PermissionOutcome.DENY
                && isRiskyAfterUntrustedContent(request, operation)) {
            // Defense in depth only: this reduces blast radius, it does not detect injection.
            return new PermissionDecision(PermissionOutcome.ASK,
                    "ask: destructive, network or exec operation follows untrusted content");
        }
        return decision;
    }

    public void record(PermissionRequest request, PermissionDecision decision) {
        if (request == null || decision == null) {
            return;
        }
        // The bounded memory copy feeds the in-app viewer even when a durable log exists.
        String entry = "time=" + decision.getDecidedAt() + " "
                + AuditLog.eventText(request, decision);
        synchronized (this.memoryAudit) {
            this.memoryAudit.add(entry);
            while (this.memoryAudit.size() > MAX_MEMORY_AUDIT) {
                this.memoryAudit.remove(0);
            }
        }
        if (this.auditLog != null) {
            this.auditLog.append(request, decision);
        }
    }

    private void installDefaultRules() {
        addDefault(PermissionOutcome.ALLOW, "read");
        addDefault(PermissionOutcome.ALLOW, "search");
        addDefault(PermissionOutcome.ALLOW, "list");
        addDefault(PermissionOutcome.ALLOW, "inspect");
        addDefault(PermissionOutcome.ALLOW, "git_status");
        addDefault(PermissionOutcome.ALLOW, "git_diff");
        addDefault(PermissionOutcome.ALLOW, "git_log");
        addDefault(PermissionOutcome.ALLOW, "git_branch");
        addDefault(PermissionOutcome.ASK, "write");
        addDefault(PermissionOutcome.ASK, "create");
        addDefault(PermissionOutcome.ASK, "edit");
        addDefault(PermissionOutcome.ASK, "replace");
        addDefault(PermissionOutcome.ASK, "move");
        addDefault(PermissionOutcome.ASK, "delete");
        addDefault(PermissionOutcome.ASK, "execute");
        addDefault(PermissionOutcome.ASK, "network");
        addDefault(PermissionOutcome.ASK, "git_add");
        addDefault(PermissionOutcome.ASK, "git_commit");
        installFileTypeDefaults();
        installResourceDefault();
    }

    private void installFileTypeDefaults() {
        // Executable and script types are never silently allowed by extension alone.
        addFileTypeDefault(PermissionOutcome.ASK, ".exe");
        addFileTypeDefault(PermissionOutcome.ASK, ".bat");
        addFileTypeDefault(PermissionOutcome.ASK, ".cmd");
        addFileTypeDefault(PermissionOutcome.ASK, ".ps1");
        addFileTypeDefault(PermissionOutcome.ASK, ".sh");
        addFileTypeDefault(PermissionOutcome.ASK, ".jar");
        // Common private-key and keystore types are treated like credential paths.
        addFileTypeDefault(PermissionOutcome.DENY, ".pem");
        addFileTypeDefault(PermissionOutcome.DENY, ".key");
        addFileTypeDefault(PermissionOutcome.DENY, ".p12");
        addFileTypeDefault(PermissionOutcome.DENY, ".pfx");
        addFileTypeDefault(PermissionOutcome.DENY, ".keystore");
        addFileTypeDefault(PermissionOutcome.DENY, ".kdbx");
    }

    private void installResourceDefault() {
        PermissionRule rule = new PermissionRule();
        rule.setEffect(PermissionOutcome.ASK);
        rule.setMaxEstimatedTokens(DEFAULT_MAX_ESTIMATED_TOKENS);
        rule.setMaxEstimatedBytes(DEFAULT_MAX_ESTIMATED_BYTES);
        rule.setMaxProcessCount(DEFAULT_MAX_PROCESS_COUNT);
        addDefaultRule(rule);
    }

    private void addDefault(PermissionOutcome effect, String operation) {
        PermissionRule rule = new PermissionRule();
        rule.setEffect(effect);
        rule.setOperation(operation);
        addDefaultRule(rule);
    }

    private void addDefaultRule(PermissionRule rule) {
        this.rules.add(rule);
        this.defaultRules.add(rule);
        this.defaultRuleIds.add(rule.getId());
    }

    private void addFileTypeDefault(PermissionOutcome effect, String fileType) {
        PermissionRule rule = new PermissionRule();
        rule.setEffect(effect);
        rule.setFileType(fileType);
        // File-type defaults outrank the plain operation defaults, but not deny precedence.
        rule.setPriority(10);
        addDefaultRule(rule);
    }

    private RuleMatch bestMatch(PermissionRequest request, String tool, String operation,
            String path, String command) {
        RuleMatch result = new RuleMatch();
        for (int index = 0; index < this.rules.size(); index++) {
            PermissionRule rule = this.rules.get(index);
            if (!rule.isEnabled() || hasResourceBounds(rule)
                    || !matchesRequest(rule, request, tool, operation, path, command)) {
                continue;
            }
            if (rule.getEffect() == PermissionOutcome.DENY) {
                if (result.denyRule == null || stronger(rule, result.denyRule)) {
                    result.denyRule = rule;
                }
                continue;
            }
            if (result.bestRule == null || stronger(rule, result.bestRule)) {
                result.bestRule = rule;
            }
        }
        return result;
    }

    /** Returns the strongest resource-limit rule the request exceeds, or null. */
    private PermissionRule resourceLimitRule(PermissionRequest request, String tool,
            String operation, String path, String command) {
        PermissionRule result = null;
        for (int index = 0; index < this.rules.size(); index++) {
            PermissionRule rule = this.rules.get(index);
            if (!rule.isEnabled() || !matchesRequest(rule, request, tool, operation, path, command)
                    || !matchesResourceLimit(rule, request)) {
                continue;
            }
            if (result == null || resourceStronger(rule, result)) {
                result = rule;
            }
        }
        return result;
    }

    private boolean resourceStronger(PermissionRule candidate, PermissionRule current) {
        boolean candidateDenies = candidate.getEffect() == PermissionOutcome.DENY;
        boolean currentDenies = current.getEffect() == PermissionOutcome.DENY;
        if (candidateDenies != currentDenies) {
            return candidateDenies;
        }
        return stronger(candidate, current);
    }

    private boolean hasResourceBounds(PermissionRule rule) {
        return rule.getMaxEstimatedTokens() >= 0L
                || rule.getMaxEstimatedBytes() >= 0L
                || rule.getMaxProcessCount() >= 0;
    }

    /**
     * True when the rule declares at least one bound and the request declares a
     * value above it. Unknown values are never treated as zero, so they cannot
     * satisfy or violate a specific bound.
     */
    private boolean matchesResourceLimit(PermissionRule rule, PermissionRequest request) {
        boolean bounded = hasResourceBounds(rule);
        if (!bounded) {
            return false;
        }
        if (rule.getMaxEstimatedTokens() >= 0L
                && request.getEstimatedTokens() > rule.getMaxEstimatedTokens()) {
            return true;
        }
        if (rule.getMaxEstimatedBytes() >= 0L
                && request.getEstimatedBytes() > rule.getMaxEstimatedBytes()) {
            return true;
        }
        return rule.getMaxProcessCount() >= 0
                && request.getProcessCount() > rule.getMaxProcessCount();
    }

    private String resourceReason(String prefix, PermissionRule rule, PermissionRequest request) {        StringBuilder detail = new StringBuilder();
        detail.append(prefix).append(": declared resource use exceeds rule ")
                .append(rule.getId()).append(" (");
        boolean first = true;
        if (rule.getMaxEstimatedTokens() >= 0L
                && request.getEstimatedTokens() > rule.getMaxEstimatedTokens()) {
            detail.append("tokens ").append(request.getEstimatedTokens())
                    .append(" > ").append(rule.getMaxEstimatedTokens());
            first = false;
        }
        if (rule.getMaxEstimatedBytes() >= 0L
                && request.getEstimatedBytes() > rule.getMaxEstimatedBytes()) {
            if (!first) {
                detail.append("; ");
            }
            detail.append("bytes ").append(request.getEstimatedBytes())
                    .append(" > ").append(rule.getMaxEstimatedBytes());
            first = false;
        }
        if (rule.getMaxProcessCount() >= 0
                && request.getProcessCount() > rule.getMaxProcessCount()) {
            if (!first) {
                detail.append("; ");
            }
            detail.append("processes ").append(request.getProcessCount())
                    .append(" > ").append(rule.getMaxProcessCount());
        }
        return detail.append(")").toString();
    }

    private boolean matchesRequest(PermissionRule rule, PermissionRequest request, String tool,
            String operation, String path, String command) {
        return matchesPattern(rule.getWorkspace(), text(request.getWorkspace()))
                && matchesPattern(rule.getProject(), text(request.getProject()))
                && matchesPattern(rule.getTool(), tool)
                && matchesPattern(rule.getOperation(), operation)
                && matchesPattern(rule.getPathPattern(), path)
                && matchesPattern(rule.getFileType(), text(request.getFileType()))
                && matchesPattern(rule.getCommandPattern(), command)
                && matchesPattern(rule.getMcpServer(), text(request.getMcpServer()))
                && matchesPattern(rule.getMcpTool(), text(request.getMcpTool()));
    }

    private boolean stronger(PermissionRule candidate, PermissionRule current) {
        if (candidate.getPriority() != current.getPriority()) {
            return candidate.getPriority() > current.getPriority();
        }
        return specificity(candidate) > specificity(current);
    }

    private int specificity(PermissionRule rule) {
        int dimensions = 0;
        int length = 0;
        dimensions += countIfExplicit(rule.getWorkspace());
        dimensions += countIfExplicit(rule.getProject());
        dimensions += countIfExplicit(rule.getTool());
        dimensions += countIfExplicit(rule.getOperation());
        dimensions += countIfExplicit(rule.getPathPattern());
        dimensions += countIfExplicit(rule.getFileType());
        dimensions += countIfExplicit(rule.getCommandPattern());
        dimensions += countIfExplicit(rule.getMcpServer());
        dimensions += countIfExplicit(rule.getMcpTool());
        length += lengthIfExplicit(rule.getWorkspace());
        length += lengthIfExplicit(rule.getProject());
        length += lengthIfExplicit(rule.getTool());
        length += lengthIfExplicit(rule.getOperation());
        length += lengthIfExplicit(rule.getPathPattern());
        length += lengthIfExplicit(rule.getFileType());
        length += lengthIfExplicit(rule.getCommandPattern());
        length += lengthIfExplicit(rule.getMcpServer());
        length += lengthIfExplicit(rule.getMcpTool());
        return dimensions * 1000000 + length;
    }

    private int countIfExplicit(String pattern) {
        return lengthIfExplicit(pattern) > 0 ? 1 : 0;
    }

    private int lengthIfExplicit(String pattern) {
        if (pattern == null || pattern.length() == 0 || pattern.equals("*")) {
            return 0;
        }
        return pattern.length();
    }

    private boolean matchesPattern(String pattern, String value) {
        if (pattern == null || pattern.length() == 0 || pattern.equals("*")) {
            return true;
        }
        String candidate = value == null ? "" : value;
        if (pattern.endsWith("*")) {
            return candidate.toLowerCase(Locale.ROOT)
                    .startsWith(pattern.substring(0, pattern.length() - 1).toLowerCase(Locale.ROOT));
        }
        return pattern.equalsIgnoreCase(candidate);
    }

    private boolean insideWorkspace(PermissionRequest request, String path) {
        String workspace = text(request.getWorkspace());
        if (workspace.length() == 0 || path.length() == 0) {
            return true;
        }
        if (PathGuard.hasTraversal(path)) {
            return false;
        }
        try {
            return PathGuard.resolveWithin(Paths.get(workspace), path) != null;
        } catch (InvalidPathException error) {
            return false;
        }
    }

    private boolean isMcpRequest(PermissionRequest request, String tool) {
        return isMcpTool(tool) || text(request.getMcpServer()).length() > 0
                || text(request.getMcpTool()).length() > 0;
    }

    private boolean isMcpTool(String tool) {
        String lower = tool.toLowerCase(Locale.ROOT);
        return lower.startsWith("mcp:") || lower.startsWith("mcp_");
    }

    /**
     * A rule trusts an MCP caller only when it is an allow rule, matches the
     * request, and names at least one MCP identity explicitly. A wildcard rule
     * is never treated as trust.
     */
    private boolean hasExplicitMcpAllow(PermissionRequest request, String tool, String operation,
            String path, String command) {
        for (int index = 0; index < this.rules.size(); index++) {
            PermissionRule rule = this.rules.get(index);
            if (!rule.isEnabled()) {
                continue;
            }
            PermissionOutcome effect = rule.getEffect();
            if (effect != PermissionOutcome.ALLOW && effect != PermissionOutcome.ALLOW_ONCE
                    && effect != PermissionOutcome.ALLOW_WITHIN_SCOPE) {
                continue;
            }
            boolean namesMcp = isMcpTool(text(rule.getTool()))
                    || lengthIfExplicit(rule.getMcpServer()) > 0
                    || lengthIfExplicit(rule.getMcpTool()) > 0;
            if (!namesMcp) {
                continue;
            }
            if (matchesRequest(rule, request, tool, operation, path, command)) {
                return true;
            }
        }
        return false;
    }

    private boolean mentionsCredential(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        for (int index = 0; index < CREDENTIAL_MARKERS.length; index++) {
            if (lower.contains(CREDENTIAL_MARKERS[index])) {
                return true;
            }
        }
        return false;
    }

    private boolean isPolicyChange(String operation, String path) {
        if (operation.contains("policy") || operation.contains("permission")) {
            if (operation.contains("write") || operation.contains("modify") || operation.contains("set")
                    || operation.contains("create") || operation.contains("delete")
                    || operation.contains("add") || operation.contains("clear")) {
                return true;
            }
        }
        String lowerPath = path.toLowerCase(Locale.ROOT);
        return lowerPath.contains("policy.json") || lowerPath.contains("permissions.json")
                || lowerPath.contains("security-policy");
    }

    private boolean isRiskyAfterUntrustedContent(PermissionRequest request, String operation) {
        if (request.isDestructive()) {
            return true;
        }
        return operation.equals("execute") || operation.equals("network")
                || operation.equals("delete") || operation.equals("move")
                || operation.equals("write") || operation.equals("create")
                || operation.equals("edit") || operation.equals("replace")
                || operation.equals("git_add") || operation.equals("git_commit");
    }

    private String describe(PermissionRule rule, String operation) {
        return rule.getEffect().name().toLowerCase(Locale.ROOT) + ": rule " + rule.getId()
                + " matches operation '" + operation + "'";
    }

    private String normalizeOperation(String operation) {
        String normalized = normalizeFileOperation(operation);
        if (!normalized.equals(operation)) {
            return normalized;
        }
        normalized = normalizeCommandOperation(operation);
        if (!normalized.equals(operation)) {
            return normalized;
        }
        return normalizeGitOperation(operation);
    }

    private static String normalizeFileOperation(String operation) {
        if (operation.equals("file_read")) {
            return "read";
        }
        if (operation.equals("file_search")) {
            return "search";
        }
        if (operation.equals("file_write") || operation.equals("file_edit")) {
            return "write";
        }
        if (operation.equals("file_create")) {
            return "create";
        }
        if (operation.equals("file_delete")) {
            return "delete";
        }
        return operation;
    }

    private static String normalizeCommandOperation(String operation) {
        if (operation.equals("command") || operation.equals("shell")
                || operation.equals("run_command")) {
            return "execute";
        }
        if (operation.equals("status") || operation.equals("git status")) {
            return "git_status";
        }
        if (operation.equals("diff") || operation.equals("git diff")) {
            return "git_diff";
        }
        return operation;
    }

    private static String normalizeGitOperation(String operation) {
        if (operation.equals("git log")) {
            return "git_log";
        }
        if (operation.equals("git branch")) {
            return "git_branch";
        }
        if (operation.equals("git add")) {
            return "git_add";
        }
        if (operation.equals("git commit")) {
            return "git_commit";
        }
        return operation;
    }

    private String text(String value) {
        return value == null ? "" : value;
    }

    /** Deny first, then higher priority, then a stable id order. */
    private static final class RuleOrder implements Comparator<PermissionRule> {

        public int compare(PermissionRule first, PermissionRule second) {
            int effect = effectRank(first) - effectRank(second);
            if (effect != 0) {
                return effect;
            }
            int priority = second.getPriority() - first.getPriority();
            if (priority != 0) {
                return priority;
            }
            return String.valueOf(first.getId()).compareTo(String.valueOf(second.getId()));
        }

        private int effectRank(PermissionRule rule) {
            if (rule.getEffect() == PermissionOutcome.DENY) {
                return 0;
            }
            if (rule.getEffect() == PermissionOutcome.ASK) {
                return 1;
            }
            return 2;
        }
    }

    private static final class RuleMatch {
        private PermissionRule bestRule;
        private PermissionRule denyRule;
    }
}
