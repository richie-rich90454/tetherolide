package com.tetherolide.policy;

import java.nio.file.InvalidPathException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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

    private final List<PermissionRule> rules;
    private final AuditLog auditLog;
    private final List<String> memoryAudit;

    public DefaultPermissionEngine() {
        this(null);
    }

    public DefaultPermissionEngine(AuditLog auditLogValue) {
        this.rules = new ArrayList<PermissionRule>();
        this.auditLog = auditLogValue;
        this.memoryAudit = new ArrayList<String>();
        installDefaultRules();
    }

    public void addRule(PermissionRule rule) {
        if (rule != null) {
            this.rules.add(rule);
        }
    }

    public void clearRules() {
        this.rules.clear();
    }

    public List<String> auditTrail() {
        return new ArrayList<String>(this.memoryAudit);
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

        if (request.isUntrustedContent() && outcome != PermissionOutcome.DENY
                && isRiskyAfterUntrustedContent(request, operation)) {
            // Defense in depth only: this reduces blast radius, it does not detect injection.
            outcome = PermissionOutcome.ASK;
            reason = "ask: destructive, network or exec operation follows untrusted content";
        }
        return new PermissionDecision(outcome, reason);
    }

    public void record(PermissionRequest request, PermissionDecision decision) {
        if (request == null || decision == null) {
            return;
        }
        if (this.auditLog != null) {
            this.auditLog.append(request, decision);
        } else {
            this.memoryAudit.add(AuditLog.eventText(request, decision));
            if (this.memoryAudit.size() > MAX_MEMORY_AUDIT) {
                this.memoryAudit.remove(0);
            }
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
        this.rules.add(rule);
    }

    private void addDefault(PermissionOutcome effect, String operation) {
        PermissionRule rule = new PermissionRule();
        rule.setEffect(effect);
        rule.setOperation(operation);
        this.rules.add(rule);
    }

    private void addFileTypeDefault(PermissionOutcome effect, String fileType) {
        PermissionRule rule = new PermissionRule();
        rule.setEffect(effect);
        rule.setFileType(fileType);
        // File-type defaults outrank the plain operation defaults, but not deny precedence.
        rule.setPriority(10);
        this.rules.add(rule);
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
        if (operation.equals("command") || operation.equals("shell") || operation.equals("run_command")) {
            return "execute";
        }
        if (operation.equals("status") || operation.equals("git status")) {
            return "git_status";
        }
        if (operation.equals("diff") || operation.equals("git diff")) {
            return "git_diff";
        }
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

    private static final class RuleMatch {
        private PermissionRule bestRule;
        private PermissionRule denyRule;
    }
}
