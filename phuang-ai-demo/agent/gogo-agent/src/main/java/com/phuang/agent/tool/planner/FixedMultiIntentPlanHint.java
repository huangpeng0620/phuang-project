package com.phuang.agent.tool.planner;

import io.agentscope.core.plan.PlanNotebook;
import io.agentscope.core.plan.hint.PlanToHint;
import io.agentscope.core.plan.model.Plan;
import io.agentscope.core.plan.model.SubTask;
import io.agentscope.core.plan.model.SubTaskState;

/**
 * Hint for executing a precomputed plan without inviting the agent to create or revise one.
 */
public class FixedMultiIntentPlanHint implements PlanToHint {

    @Override
    public String generateHint(Plan plan) {
        return generateHint(plan, null);
    }

    @Override
    public String generateHint(Plan plan, PlanNotebook planNotebook) {
        if (plan == null || plan.getSubtasks() == null || plan.getSubtasks().isEmpty()) {
            return null;
        }

        StringBuilder hint = new StringBuilder("<system-hint>\n")
                .append("整体目标：").append(plan.getDescription()).append('\n');
        int currentIndex = -1;
        int nextIndex = -1;
        for (int i = 0; i < plan.getSubtasks().size(); i++) {
            SubTask step = plan.getSubtasks().get(i);
            if (step.getState() == SubTaskState.IN_PROGRESS) {
                currentIndex = i;
                break;
            }
            if (step.getState() == SubTaskState.TODO) {
                currentIndex = i;
                break;
            }
        }

        if (currentIndex < 0) {
            hint.append("当前计划中的任务均已完成或放弃。调用 finish_plan 结束计划，并向用户汇总结果。\n");
        } else {
            SubTask current = plan.getSubtasks().get(currentIndex);
            hint.append("当前任务（第 ").append(currentIndex + 1).append(" 项）：")
                    .append(current.getName()).append('\n')
                    .append("当前任务说明：").append(current.getDescription()).append('\n')
                    .append("预期结果：").append(current.getExpectedOutcome()).append('\n')
                    .append("任务状态：").append(current.getState().getValue()).append('\n');
            for (int i = currentIndex + 1; i < plan.getSubtasks().size(); i++) {
                if (plan.getSubtasks().get(i).getState() == SubTaskState.TODO) {
                    nextIndex = i;
                    break;
                }
            }
            if (nextIndex >= 0) {
                SubTask next = plan.getSubtasks().get(nextIndex);
                hint.append("下一任务（第 ").append(nextIndex + 1).append(" 项）：")
                        .append(next.getName()).append("；").append(next.getDescription()).append('\n');
            } else {
                hint.append("下一任务：无；当前任务完成后结束计划并汇总。\n");
            }
            hint.append("严格按预设顺序执行。使用 update_subtask_state 将当前任务设为 in_progress，完成后调用 finish_subtask。"
                    + "需要澄清或确认时，使用 ask_user 并保持当前任务未完成；用户回复后继续当前任务。"
                    + "不要创建、增删、改写或跳过计划任务。\n");
        }
        return hint.append("</system-hint>").toString();
    }
}
