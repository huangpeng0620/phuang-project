package com.phuang.agent.hook;

import io.agentscope.core.hook.Hook;
import io.agentscope.core.hook.HookEvent;
import io.agentscope.core.hook.PreReasoningEvent;
import io.agentscope.core.hook.PreSummaryEvent;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.plan.PlanNotebook;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * 核心作用: 用来根据行程计划的状态, 调整 ItineraryPlanAgent 每次调用模型时的深度思考配置, 目的是在制定计划时充分思考, 在执行计划时减少等待和 token 消耗
 * <p>
 * 注意:
 * - 模型的深度思考是一种生成方式, 收到问题后, 模型会先用一部分计算和 token 分析问题、处理条件，再生成最终回答, 它常用于需要多步推理、比较或规划的任务;
 * - 深度思考会增加延迟, 也可能消耗更多 token, 开启后仍可能推理出错, 具体效果取决于模型和任务;
 * - 当前这个 Hook 只挂在 ItineraryPlanAgent 上;
 * </p>
 */
@Slf4j
public class PlanAwareThinkingHook implements Hook {

    private final PlanNotebook planNotebook;

    private final int thinkingBudget;

    public PlanAwareThinkingHook(PlanNotebook planNotebook, int thinkingBudget) {
        this.planNotebook = planNotebook;
        this.thinkingBudget = thinkingBudget;
    }

    @Override
    public <T extends HookEvent> Mono<T> onEvent(T event) {
        switch (event) {
            case PreReasoningEvent e -> handleReasoning(e);
            case PreSummaryEvent e -> enableThinking(e);  // final summary 开启
            default -> {
            }
        }
        return Mono.just(event);
    }

    private void handleReasoning(PreReasoningEvent event) {
        boolean planning = isPlanning();
        log.info("[PLAN_THINKING] agent={}, model={}, isPlanning={}, currentPlan={}",
                event.getAgent() != null ? event.getAgent().getName() : "unknown",
                event.getModelName(),
                planning,
                planNotebook.getCurrentPlan());
        if (planning) {
            // Planning 阶段: 什么都不用做，默认用思考模式
        } else {
            // Execute 阶段: 关闭思考，快速执行
            disableThinking(event);
        }
    }

    /**
     * Plan 未创建 = 还在 Planning 阶段
     */
    private boolean isPlanning() {
        return planNotebook.getCurrentPlan() == null;
    }

    /**
     * 用于迭代次数耗尽后的兜底总结,用于给这次兜底总结设置思考预算
     * <p>
     *  当前构建 Hook 时传入的 thinkingBudget 是 2048, 表示这次总结最多分配约 2048 个 token 用于思考, 实际行为仍取决于所用模型和服务端对该参数的支持
     * </p>
     * @param event
     */
    private void enableThinking(PreSummaryEvent event) {
        log.info("[PLAN_THINKING] Summary 阶段 → 开启深度思考, thinkingBudget={}", thinkingBudget);
        event.setGenerateOptions(GenerateOptions.builder()
                .cacheControl(true)
                .thinkingBudget(thinkingBudget)
                .build());
    }

    /**
     * 关闭深度思考
     * <p>
     *  虽然模型默认设置了 enableThinking(true), 但 disableThinking() 添加的 enable_thinking = false 会在请求体组装时覆盖这一轮的对应参数, 所以这一轮可以关闭深度思考
     * </p>
     * @param event
     */
    private void disableThinking(PreReasoningEvent event) {
        log.info("[PLAN_THINKING] Execute 阶段 → 关闭思考 (enable_thinking=false)");
        event.setGenerateOptions(GenerateOptions.builder()
                // 保住隐式缓存
                .cacheControl(true)
                // 关闭思考
                .additionalBodyParam("enable_thinking", false)
                .build());
    }
}
