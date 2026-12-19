package com.phuang.agent.session;

import io.agentscope.core.plan.model.Plan;
import io.agentscope.core.session.Session;
import io.agentscope.core.state.PlanNotebookState;
import io.agentscope.core.state.SimpleSessionKey;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 读取会话中「多意图固定计划」的进行状态
 *
 * <p>多意图计划挂在 MasterAgent 的 PlanNotebook 上，随 {@code PlanNotebookState} 落库
 * （key 为 {@code sessionId:MasterAgent}）。而继续信号（确认/继续/好的 …）默认会直接复用
 * 「上次活跃 Agent」续跑，多意图回合里那个 Agent 往往是最后被调用的子智能体，于是计划被搁置：
 * 剩余子任务不再执行、{@code finish_plan} 也永远调不到。</p>
 *
 * <p>这里提供「是否还有未结束的多意图计划」的判定，供路由层把这类继续信号交回 MasterAgent。
 * 判定为真包含两种状态：仍有 TODO/IN_PROGRESS 子任务的执行态，以及子任务已全部结束但尚未调用
 * {@code finish_plan} 的收尾态——两者都需要 MasterAgent 继续接管。</p>
 *
 * @author huangpeng
 */
@Slf4j
@Component
public class MultiIntentPlanSessionStore {

    /**
     * Session 中存储 PlanNotebook 状态的 field 名称，
     * 对应 PlanNotebook 默认 {@code keyPrefix（planNotebook）+ "_state"} 的落库约定
     */
    private static final String PLAN_NOTEBOOK_STATE_FIELD = "planNotebook_state";

    /**
     * MasterAgent 状态的 key 后缀，与「sessionId:agentName」的 Session 约定一致
     */
    private static final String MASTER_AGENT_SESSION_KEY_SUFFIX = ":MasterAgent";

    @Autowired
    private Session session;

    /**
     * 查询指定会话是否还有未结束的多意图计划
     *
     * @param sessionId 会话 ID
     * @return true 表示计划仍挂在 MasterAgent 上（尚未 {@code finish_plan}）
     */
    public boolean hasOngoingPlan(String sessionId) {
        return currentPlan(sessionId) != null;
    }

    /**
     * 读取会话当前挂着的多意图计划
     *
     * 既是「多意图是否进行中」的判定依据，也是 MasterAgent 决定是否挂载 PlanNotebook 的依据。
     *
     * @param sessionId 会话 ID
     * @return 当前计划；没有计划或已 {@code finish_plan} 时返回 {@code null}
     */
    private Plan currentPlan(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return null;
        }
        try {
            return session.get(buildSessionKey(sessionId), PLAN_NOTEBOOK_STATE_FIELD, PlanNotebookState.class)
                    .map(PlanNotebookState::currentPlan)
                    .orElse(null);
        } catch (Exception e) {
            log.warn("[MultiIntentPlanSessionStore] 读取多意图计划失败, sessionId={}", sessionId, e);
            return null;
        }
    }

    private SimpleSessionKey buildSessionKey(String sessionId) {
        return SimpleSessionKey.of(sessionId + MASTER_AGENT_SESSION_KEY_SUFFIX);
    }
}
