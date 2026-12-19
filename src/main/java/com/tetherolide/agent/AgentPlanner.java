package com.tetherolide.agent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Bounded planner: reads a strict JSON plan from model text, else derives a small plan. */
public class AgentPlanner {

    public static final int MAX_PLAN_STEPS = 8;
    public static final String PLAN_SOURCE_MODEL = "model";
    public static final String PLAN_SOURCE_FALLBACK = "fallback";

    public static final String PLAN_CONTRACT =
        "Return {\"steps\":[{\"id\":\"s1\",\"description\":\"what to do\","
        + "\"dependsOn\":[],\"risk\":\"low\"}]} with at most " + MAX_PLAN_STEPS
        + " steps, unique ids, dependencies naming earlier ids only, "
        + "and risk of low, medium or high.";

    /** Builds a plan from model text when it is valid, otherwise uses a deterministic plan. */
    public AgentPlan plan(String task, String workspace, List<String> toolNames,
                          AgentBudget budget, String modelText) {
        int cap = stepCap(budget);
        AgentPlan modelPlan = parseModelPlan(modelText, cap);
        if (modelPlan != null) {
            return modelPlan;
        }
        return fallback(task, workspace, toolNames, cap);
    }

    /** Deterministic-only form used when a resumed run cannot re-query the model. */
    public AgentPlan plan(String task, String workspace, List<String> toolNames,
                          AgentBudget budget) {
        return plan(task, workspace, toolNames, budget, "");
    }

    private int stepCap(AgentBudget budget) {
        AgentBudget limits = budget == null ? new AgentBudget() : budget;
        int cap = limits.getMaxIterations();
        if (cap > MAX_PLAN_STEPS) {
            cap = MAX_PLAN_STEPS;
        }
        if (cap < 1) {
            cap = 1;
        }
        return cap;
    }

    private AgentPlan parseModelPlan(String modelText, int cap) {
        if (modelText == null || modelText.length() == 0) {
            return null; // why: empty model text has no plan
        }
        int stepsStart = AgentJson.arrayStart(modelText, "steps");
        ArrayList<String> objects = AgentJson.objectsBetween(modelText, stepsStart);
        if (objects.size() == 0) {
            return null; // why: no step objects were found
        }
        AgentPlan plan = new AgentPlan();
        plan.setSource(PLAN_SOURCE_MODEL);
        HashSet<String> ids = new HashSet<String>();
        for (int index = 0; index < objects.size() && plan.getSteps().size() < cap; index++) {
            String object = objects.get(index);
            String id = AgentJson.field(object, "id");
            String description = AgentJson.field(object, "description");
            if (id.length() == 0 || description.length() == 0 || ids.contains(id)) {
                return null; // why: a missing field or duplicate id invalidates the plan
            }
            ids.add(id);
            PlanStep step = new PlanStep();
            step.setId(id);
            step.setDescription(description);
            step.setRisk(normalizeRisk(AgentJson.field(object, "risk")));
            int dependenciesStart = AgentJson.arrayStart(object, "dependsOn");
            step.setDependsOn(AgentJson.stringArrayBetween(object, dependenciesStart));
            step.setStatus(PlanStep.STATUS_PENDING);
            plan.getSteps().add(step);
        }
        pruneDependencies(plan, ids);
        if (!isAcyclic(plan)) {
            return null; // why: a cyclic plan is rejected
        }
        return plan;
    }

    private AgentPlan fallback(String task, String workspace, List<String> toolNames, int cap) {
        AgentPlan plan = new AgentPlan();
        plan.setSource(PLAN_SOURCE_FALLBACK);
        String shortTask = shorten(task);
        String shortWorkspace = shorten(workspace);
        String tools = toolList(toolNames);

        PlanStep inspect = new PlanStep();
        inspect.setId("s1");
        inspect.setDescription("Inspect workspace " + shortWorkspace + " using tools " + tools
            + " for: " + shortTask);
        inspect.setRisk("low");

        PlanStep act = new PlanStep();
        act.setId("s2");
        act.setDescription("Carry out the requested work for: " + shortTask);
        act.setRisk("medium");
        ArrayList<String> actDepends = new ArrayList<String>();
        actDepends.add("s1");
        act.setDependsOn(actDepends);

        PlanStep verify = new PlanStep();
        verify.setId("s3");
        verify.setDescription("Verify the result for: " + shortTask);
        verify.setRisk("low");
        ArrayList<String> verifyDepends = new ArrayList<String>();
        verifyDepends.add("s2");
        verify.setDependsOn(verifyDepends);

        ArrayList<PlanStep> candidates = new ArrayList<PlanStep>();
        candidates.add(inspect);
        candidates.add(act);
        candidates.add(verify);
        for (int index = 0; index < cap && index < candidates.size(); index++) {
            plan.getSteps().add(candidates.get(index));
        }
        HashSet<String> ids = new HashSet<String>();
        for (int index = 0; index < plan.getSteps().size(); index++) {
            ids.add(plan.getSteps().get(index).getId());
        }
        pruneDependencies(plan, ids);
        return plan;
    }

    private void pruneDependencies(AgentPlan plan, HashSet<String> ids) {
        for (int index = 0; index < plan.getSteps().size(); index++) {
            PlanStep step = plan.getSteps().get(index);
            List<String> dependencies = step.getDependsOn();
            ArrayList<String> kept = new ArrayList<String>();
            for (int position = 0; position < dependencies.size(); position++) {
                String dependency = dependencies.get(position);
                if (ids.contains(dependency) && !dependency.equals(step.getId())) {
                    kept.add(dependency);
                }
            }
            step.setDependsOn(kept);
        }
    }

    private boolean isAcyclic(AgentPlan plan) {
        HashSet<String> visiting = new HashSet<String>();
        HashSet<String> done = new HashSet<String>();
        for (int index = 0; index < plan.getSteps().size(); index++) {
            PlanStep step = plan.getSteps().get(index);
            if (hasCycle(step, visiting, done, plan)) {
                return false;
            }
        }
        return true;
    }

    private boolean hasCycle(PlanStep step, HashSet<String> visiting, HashSet<String> done,
                             AgentPlan plan) {
        if (done.contains(step.getId())) {
            return false;
        }
        if (visiting.contains(step.getId())) {
            return true;
        }
        visiting.add(step.getId());
        List<String> dependencies = step.getDependsOn();
        for (int index = 0; index < dependencies.size(); index++) {
            PlanStep dependency = plan.find(dependencies.get(index));
            if (dependency != null && hasCycle(dependency, visiting, done, plan)) {
                return true;
            }
        }
        visiting.remove(step.getId());
        done.add(step.getId());
        return false;
    }

    private String normalizeRisk(String value) {
        if ("low".equals(value) || "high".equals(value)) {
            return value;
        }
        return "medium";
    }

    private String toolList(List<String> toolNames) {
        if (toolNames == null || toolNames.size() == 0) {
            return "none";
        }
        StringBuilder text = new StringBuilder();
        int count = Math.min(4, toolNames.size());
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                text.append(", ");
            }
            text.append(shorten(toolNames.get(index)));
        }
        return text.toString();
    }

    private String shorten(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
        return text.length() > 80 ? text.substring(0, 80) : text;
    }
}
