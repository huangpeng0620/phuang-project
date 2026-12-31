package com.phuang.agent;

import com.phuang.agent.common.PromptLoader;
import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.AgentSessionContextHolder;
import com.phuang.agent.hook.AgentExecutionLoggerHook;
import com.phuang.agent.hook.ProgressNotifierHook;
import com.phuang.agent.hook.SessionPersistenceHook;
import com.phuang.agent.memory.AgentMemoryFactory;
import com.phuang.agent.memory.TravelPreferenceLongTermMemoryFactory;
import com.phuang.agent.tool.planner.FixedMultiIntentPlanHint;
import com.phuang.agent.session.MultiIntentPlanSessionStore;
import com.phuang.agent.tool.UserInteractionTools;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.hook.PendingToolRecoveryHook;
import io.agentscope.core.memory.LongTermMemory;
import io.agentscope.core.memory.LongTermMemoryMode;
import io.agentscope.core.memory.autocontext.AutoContextHook;
import io.agentscope.core.model.ExecutionConfig;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.plan.PlanNotebook;
import io.agentscope.core.tool.ToolExecutionContext;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.subagent.SubAgentConfig;
import io.agentscope.core.tool.subagent.SubAgentProvider;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/***
 * 主智能体
 */
@Slf4j
@Configuration("masterAgentConfiguration")
public class MasterAgent {

    public static final String NAME = "MasterAgent";

    /**
     * 主 Agent 工具执行超时（分钟）
     */
    private static final int TOOL_TIMEOUT_MINUTES = 15;

    /**
     * 主 Agent 最大推理迭代次数
     */
    private static final int MAX_ITERATIONS = 15;

    @Autowired
    @Qualifier("strongModel")
    private Model strongModel;

    @Autowired
    @Qualifier("stableModel")
    private Model stableModel;

    @Resource
    private ApplicationContext context;

    @Resource
    private AgentExecutionLoggerHook executionLoggerHook;

    @Resource
    private ProgressNotifierHook progressNotifierHook;

    @Resource
    private SessionPersistenceHook sessionPersistenceHook;

    @Resource
    private TravelPreferenceLongTermMemoryFactory memoryFactory;

    @Resource
    private MultiIntentPlanSessionStore multiIntentPlanSessionStore;

    @Bean(name = "masterAgent")
    @Scope("prototype")
    public ReActAgent build() {
        return buildAgent(null);
    }

    /** Create a MasterAgent with a caller-provided, already prepared PlanNotebook. */
    public ReActAgent buildWithPlanNotebook(PlanNotebook planNotebook) {
        if (planNotebook == null) {
            throw new IllegalArgumentException("planNotebook must not be null");
        }
        return buildAgent(planNotebook);
    }

    /** Build a MasterAgent with stateful capabilities matching the current Session. */
    public ReActAgent buildFromSessionState() {
        AgentSessionContext sessionCtx = AgentSessionContextHolder.get();
        if (sessionCtx == null) {
            return buildAgent(null);
        }

        // 计划仍挂在会话上才挂载 PlanNotebook：否则无计划可恢复，模型也没有 plan 类工具可用
        boolean hasPlan = multiIntentPlanSessionStore.hasOngoingPlan(sessionCtx.getSessionId());
        log.info("[MasterAgent] 恢复 Agent 形态 sessionId={}, hasPlanNotebook={}", sessionCtx.getSessionId(), hasPlan);
        return buildAgent(hasPlan ? newPlanNotebook() : null);
    }

    public PlanNotebook newPlanNotebook() {
        return PlanNotebook.builder()
                .needUserConfirm(false)
                .planToHint(new FixedMultiIntentPlanHint())
                .build();
    }

    private ReActAgent buildAgent(PlanNotebook planNotebook) {
        // 从 ThreadLocal 读取当前会话上下文（由 AgentPipelineService 在创建本 bean 之前投影到当前线程）
        AgentSessionContext sessionCtx = AgentSessionContextHolder.get();
        String userId = sessionCtx != null ? sessionCtx.getUserId() : null;
        LongTermMemory longTermMemory = memoryFactory != null ? memoryFactory.create(userId, 20) : null;
        //工具上下文
        ToolExecutionContext toolExecutionContext = sessionCtx != null
                ? ToolExecutionContext.builder().register(sessionCtx).build()
                : ToolExecutionContext.empty();

        Toolkit toolkit = new Toolkit();
        // 支持主动向用户提问（Human-in-the-Loop）
        toolkit.registration().tool(new UserInteractionTools()).apply();

        /**
         * 这里需要将当前主智能体线程的 ThreadLocal 中的 AgentSessionContext 上下文对象传递到子智能体线程中
         * 但注意: 实际调用工具时才会创建子智能体,因此创建主智能体和子智能体可能发生在不同线程
         *
         * 解决方法:
         *      调用 AgentSessionContextHolder#bind 方法会立即从当前线程的 ThreadLocal 读到 AgentSessionContext,并把对象引用保存在返回的 Supplier 里
         * 随后当主智能体发出工具调用, AgentScope 框架创建本次调用的子智能体,即调用 manageAgentProvider.get() 方法时会之前保存的 AgentSessionContext 设置到 B 自己的 ThreadLocal,
         * 然后执行 getBean 方法获取子智能体的 Bean 对象,接着调用到 itineraryManageAgent 智能体的 build 方法,内部会调用 createToolCtx 方法读取当前线程 ThreadLocal 中的 AgentSessionContext,
         * 并将它注册到新 Agent 的 ToolExecutionContext;
         */
        Supplier<ReActAgent> manageAgentProvider = AgentSessionContextHolder.bind(() -> context.getBean("itineraryManageAgent", ReActAgent.class));

        toolkit.registration()
                .subAgent((SubAgentProvider<ReActAgent>) manageAgentProvider::get,
                        SubAgentConfig.builder()
                                .toolName("itinerary_manage_agent")
                                .description("行程单全生命周期管理：收集信息、提交审批、查询差旅单/审批状态、取消申请、修改申请。参数：message（任务描述），可选 session_id（继续会话）。")
                                .forwardEvents(false)
                                .build())
                .apply();

        Supplier<ReActAgent> planAgentProvider = AgentSessionContextHolder.bind(() -> context.getBean("itineraryPlanAgent", ReActAgent.class));
        toolkit.registration()
                .subAgent((SubAgentProvider<ReActAgent>) planAgentProvider::get,
                        SubAgentConfig.builder()
                                .toolName("itinerary_plan_agent")
                                .description("调用 ItineraryPlanAgent 处理审批通过后的行程规划、交通/酒店搜索比价与预订。参数：message（任务描述），可选 session_id（继续会话）。")
                                .forwardEvents(false)
                                .build())
                .apply();

        Supplier<ReActAgent> infoAgentProvider = AgentSessionContextHolder.bind(() -> context.getBean("infoAgent", ReActAgent.class));
        toolkit.registration()
                .subAgent((SubAgentProvider<ReActAgent>) infoAgentProvider::get,
                        SubAgentConfig.builder()
                                .toolName("info_agent")
                                .description("调用 InfoAgent 处理差旅政策、目的地景点、签证入境政策及通用公共信息查询。参数：message（任务描述），可选 session_id（继续会话）。")
                                .forwardEvents(false)
                                .build())
                .apply();

        Supplier<ReActAgent> bookingAgentProvider = AgentSessionContextHolder.bind(() -> context.getBean("bookingAgent", ReActAgent.class));
        toolkit.registration()
                .subAgent((SubAgentProvider<ReActAgent>) bookingAgentProvider::get,
                        SubAgentConfig.builder()
                                .toolName("booking_agent")
                                .description("调用 BookingAgent 处理用户确认方案后的预订执行（出票/订房/订火车票）及已有预订的取消。参数：message（含用户确认的方案编号、取消指令、以及对应的差旅单号），可选 session_id（继续会话）。")
                                .forwardEvents(false)
                                .build())
                .apply();

        ReActAgent.Builder agentBuilder = ReActAgent.builder()
                .name("MasterAgent")
                .description("智能差旅主智能体，负责协调行程管理、行程规划、信息查询、预订和报销服务")
                .model(strongModel)
                .toolkit(toolkit)
                .toolExecutionContext(toolExecutionContext)
                .toolExecutionConfig(ExecutionConfig.builder()
                        .timeout(Duration.ofMinutes(TOOL_TIMEOUT_MINUTES))
                        .maxAttempts(3)
                        .build())
                // 自动压缩/卸载大工具结果与历史，抑制多轮输入 token 膨胀（需搭配 AutoContextHook）
                .memory(AgentMemoryFactory.create(stableModel))
                .longTermMemory(longTermMemory)
                .longTermMemoryMode(LongTermMemoryMode.AGENT_CONTROL)
                .hooks(List.of(new AutoContextHook(),
                        executionLoggerHook, progressNotifierHook, sessionPersistenceHook, new PendingToolRecoveryHook()))
                .sysPrompt(PromptLoader.load("master-agent-system.md"))
                .maxIters(MAX_ITERATIONS)
                .generateOptions(GenerateOptions.builder()
                        // 开启缓存，框架会自动在每次请求时对 system messages 和 最后一条消息 加上 cache_control （https://bailian.console.aliyun.com/cn-beijing?tab=doc#/doc/?type=model&url=2862577）
                        .cacheControl(true)
                        .build());
        if (planNotebook != null) {
            agentBuilder.planNotebook(planNotebook);
        }
        ReActAgent agent = agentBuilder.build();
        if (planNotebook != null) {
            List.of("create_plan", "update_plan_info", "revise_current_plan", "recover_historical_plan", "view_historical_plans")
                    .forEach(agent.getToolkit()::removeTool);
        }
        return agent;
    }

}
