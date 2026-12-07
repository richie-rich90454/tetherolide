package com.tetherolide.policy;

import java.nio.file.InvalidPathException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Risk-based policy evaluation with deny precedence and an audit trail. */
public final class DefaultPermissionEngine implements PermissionEngine {

    private static final String[] CREDENTIAL_MARKERS = {
        ".ssh", "id_rsa", "id_ed25519", "credentials", ".aws", ".npmrc", ".netrc",
        "git-credentials", "private_key", ".env", "secret_key", "api_key", "password"
    };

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
        String tool = text(request.getTool());
        String operation = normalizeOperation(text(request.getOperation()).toLowerCase(Locale.ROOT));
        String path = text(request.getPath());
        String command = text(request.getCommand());
        String network = text(request.getNetworkDestination());

        if (mentionsCredential(path) || mentionsCredential(command)
                || mentionsCredential(network) || mentionsCredential(tool)) {
            return new PermissionDecision(PermissionOutcome.DENY,
                    "deny: credential access is never allowed");
        }
        if (request.isOutsideWorkspace() || !insideWorkspace(request, path)) {
            return new PermissionDecision(PermissionOutcome.DENY,
                    "deny: target is outside the authorized workspace or escapes it");
        }
        if (isMcpTool(tool) && !hasExplicitToolAllow(tool)) {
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
    }

    private void addDefault(PermissionOutcome effect, String operation) {
        PermissionRule rule = new PermissionRule();
        rule.setEffect(effect);
        rule.setOperation(operation);
        this.rules.add(rule);
    }

    private RuleMatch bestMatch(PermissionRequest request, String tool, String operation,
            String path, String command) {
        RuleMatch result = new RuleMatch();
        for (int index = 0; index < this.rules.size(); index++) {
            PermissionRule rule = this.rules.get(index);
            if (!rule.isEnabled() || !matchesRequest(rule, request, tool, operation, path, command)) {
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

    private boolean matchesRequest(PermissionRule rule, PermissionRequest request, String tool,
            String operation, String path, String command) {
        return matchesPattern(rule.getWorkspace(), text(request.getWorkspace()))
                && matchesPattern(rule.getTool(), tool)
                && matchesPattern(rule.getOperation(), operation)
                && matchesPattern(rule.getPathPattern(), path)
                && matchesPattern(rule.getCommandPattern(), command);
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
        dimensions += countIfExplicit(rule.getTool());
        dimensions += countIfExplicit(rule.getOperation());
        dimensions += countIfExplicit(rule.getPathPattern());
        dimensions += countIfExplicit(rule.getCommandPattern());
        length += lengthIfExplicit(rule.getWorkspace());
        length += lengthIfExplicit(rule.getTool());
        length += lengthIfExplicit(rule.getOperation());
        length += lengthIfExplicit(rule.getPathPattern());
        length += lengthIfExplicit(rule.getCommandPattern());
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

    private boolean isMcpTool(String tool) {
        String lower = tool.toLowerCase(Locale.ROOT);
        return lower.startsWith("mcp:") || lower.startsWith("mcp_");
    }

    private boolean hasExplicitToolAllow(String tool) {
        for (int index = 0; index < this.rules.size(); index++) {
            PermissionRule rule = this.rules.get(index);
            if (!rule.isEnabled() || !tool.equalsIgnoreCase(text(rule.getTool()))) {
                continue;
            }
            PermissionOutcome effect = rule.getEffect();
            if (effect == PermissionOutcome.ALLOW || effect == PermissionOutcome.ALLOW_ONCE
                    || effect == PermissionOutcome.ALLOW_WITHIN_SCOPE) {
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
