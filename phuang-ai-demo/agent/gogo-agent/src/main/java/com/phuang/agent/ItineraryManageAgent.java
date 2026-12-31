package com.phuang.agent;

import com.phuang.agent.common.PromptLoader;
import com.phuang.agent.memory.AgentMemoryFactory;
import com.phuang.agent.tool.TravelOrderConflictTools;
import com.phuang.agent.tool.TravelOrderWriteTools;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.hook.PendingToolRecoveryHook;
import io.agentscope.core.memory.autocontext.AutoContextHook;
import io.agentscope.core.tool.Toolkit;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

import java.util.List;

/**
 * 行程管理子智能体
 * <p>
 *   核心职责: 差旅申请及审批管理
 *   例如用户说: 帮我申请下周一去北京出差，周三回来，拜访客户。
 * </p>
 */
@Configuration("itineraryManageAgentConfiguration")
public class ItineraryManageAgent extends BaseSubAgent {

    /**
     *  Agent 最大推理迭代次数
     */
    private static final int MAX_ITERATIONS = 10;

    public static final String NAME = "ItineraryManageAgent";

    /**
     * 差旅单写工具集（submit_travel_approval / query_approval_status / cancel / modify）
     */
    @Resource
    protected TravelOrderWriteTools travelOrderWriteTools;

    /**
     * 行程冲突检测工具（check_travel_order_conflicts）
     */
    @Resource
    protected TravelOrderConflictTools travelOrderConflictTools;


    @Bean(name = "itineraryManageAgent")
    @Scope("prototype")
    public ReActAgent build() {
        Toolkit toolkit = new Toolkit();
        /**
         * 差旅单写/读工具集
         */
        toolkit.registration().tool(travelOrderWriteTools).apply();
        toolkit.registration().tool(travelOrderReadTools).apply();

        /**
         * 查询外部预订记录(机票/酒店/火车票等)工具集
         */
        toolkit.registration().tool(bookingReadTools).apply();

        /**
         * 行程冲突检测(时间重叠 + 跨城衍接)工具集
         */
        toolkit.registration().tool(travelOrderConflictTools).apply();

        /**
         * 用户信息查询与维护相关工具集
         */
        toolkit.registration().tool(userInfoReadTools).apply();
        toolkit.registration().tool(userInfoWriteTools).apply();
        return ReActAgent.builder()
                .name(NAME)
                .description("行程单全生命周期管理助手，负责收集信息、提交审批、查询差旅单/审批状态、取消出差申请、修改出差申请")
                .model(strongModel)
                .toolkit(toolkit)
                // 从 ThreadLocal 读取当前请求的会话上下文, 用于 ToolExecutionContext 注入
                .toolExecutionContext(createToolCtx())
                // 装配自动压缩/卸载基于内存的记忆(需搭配 AutoContextHook)
                .memory(AgentMemoryFactory.create(stableModel))
                .hooks(List.of(dynamicTimeInjectionHook, new AutoContextHook(), executionLoggerHook,
                        progressNotifierHook, sessionPersistenceHook, activeAgentPersistenceHook,
                        new PendingToolRecoveryHook()))
                .sysPrompt(PromptLoader.loadStatic("itinerary-manage-agent-system.md"))
                .maxIters(MAX_ITERATIONS)
                .toolExecutionConfig(getToolConfig())
                .generateOptions(getGenerateOptions())
                .build();
    }
}
