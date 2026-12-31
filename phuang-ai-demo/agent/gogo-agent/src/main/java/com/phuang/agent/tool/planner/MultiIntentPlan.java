package com.phuang.agent.tool.planner;

import io.agentscope.core.plan.model.SubTask;

import java.util.List;

/** Immutable, precomputed multi-intent plan passed from intent recognition to MasterAgent. */
public record MultiIntentPlan(String name, String description, String expectedOutcome, List<SubTask> steps) {

    public MultiIntentPlan {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
