package com.phuang.agent;

import com.phuang.agent.common.PromptLoader;
import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.AgentSessionContextHolder;
import com.phuang.agent.hook.PlanAwareThinkingHook;
import com.phuang.agent.hook.SearchResultCaptureHook;
import com.phuang.agent.hook.TokenUsageHook;
import com.phuang.agent.memory.AgentMemoryFactory;
import com.phuang.agent.tool.ItineraryReviewTools;
import com.phuang.agent.tool.PlanHtmlTools;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.hook.PendingToolRecoveryHook;
import io.agentscope.core.memory.LongTermMemory;
import io.agentscope.core.memory.LongTermMemoryMode;
import io.agentscope.core.memory.autocontext.AutoContextHook;
import io.agentscope.core.model.ExecutionConfig;
import io.agentscope.core.plan.PlanNotebook;
import io.agentscope.core.skill.SkillBox;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.ToolkitConfig;
import io.agentscope.core.tool.coding.ShellCommandTool;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static com.phuang.agent.hook.ToolCircuitBreakerHook.TOOL_CIRCUIT_BREAKER_GROUP;

/**
 * 行程规划子智能体
 * <p>
 *     核心职责: 行程规划、交通酒店推荐
 *     例如用户说: 帮我看看下周一去北京坐飞机还是高铁比较合适。
 * </p>
 */
@Configuration("itineraryPlanAgentConfiguration")
public class ItineraryPlanAgent extends BaseSubAgent {

    /**
     * 行程规划 Agent 最大推理迭代次数
     */
    private static final int MAX_ITERATIONS = 30;

    public static final String NAME = "ItineraryPlanAgent";

    @Resource
    protected SearchResultCaptureHook searchResultCaptureHook;

    @Resource
    protected TokenUsageHook tokenUsageHook;

    @Resource
    protected ItineraryReviewTools itineraryReviewTools;

    @Resource
    protected PlanHtmlTools planHtmlTools;

    @Bean(name = "itineraryPlanAgent")
    @Scope("prototype")
    public ReActAgent build() {
        Toolkit toolkit = new Toolkit(ToolkitConfig.builder()
                .parallel(true) // 并行工具调用
                .build());
        toolkit.createToolGroup(TOOL_CIRCUIT_BREAKER_GROUP, TOOL_CIRCUIT_BREAKER_GROUP, true);
        toolkit.registration().tool(policyTools).apply();
        toolkit.registration().tool(travelOrderReadTools).apply();
        toolkit.registration().tool(bookingReadTools).apply();
        toolkit.registration().tool(userInfoReadTools).apply();
        toolkit.registration().tool(userInfoWriteTools).apply();
        toolkit.registration().tool(apiKeyTools).apply();
        toolkit.registration().tool(destinationLiveTools).group(TOOL_CIRCUIT_BREAKER_GROUP).apply();
        toolkit.registration().tool(itineraryPlannerTools).apply();
        toolkit.registration().tool(itineraryPlanReadTools).apply();
        toolkit.registration().mcpClient(weatherMcpClient).enableTools(weatherMcpEnabledTools).apply();
        toolkit.registration().mcpClient(oriznVisaMcpClient).enableTools(oriznMcpEnabledTools).apply();

        toolkit.registration().tool(itineraryReviewTools).apply();
        toolkit.registration().tool(planHtmlTools).apply();

        SkillBox skillBox = buildPlanningSkillBox(toolkit);

        AgentSessionContext sessionCtx = AgentSessionContextHolder.get();
        String capturedSessionId = sessionCtx != null ? sessionCtx.getSessionId() : null;
        LongTermMemory longTermMemory = createLongTermMemory(memoryFactory);

        PlanNotebook planNotebook = PlanNotebook.builder()
                // 由于规划智能体本身规划完就需要用户确认才能交由预订智能体,因此这里 needUserConfirm 设置为 false 即可,表示计划推进过程中无需用户逐步确认
                .needUserConfirm(false)
                .build();

        if (capturedSessionId != null) {
            //注册了监听计划变化的回调, 用来向前端推送任务进度
            planNotebook.addChangeHook("plan_progress_notifier", (nb, plan) -> progressNotifierHook.sendPlanUpdate(capturedSessionId, plan));
        }

        ReActAgent agent = ReActAgent.builder()
                .name(NAME)
                .description("智能行程规划专家，负责方案生成、比价分析、审核修复闭环")
                .model(strongModelWithThinking)
                .memory(AgentMemoryFactory.create(stableModel))
                .longTermMemory(longTermMemory)
                .longTermMemoryMode(LongTermMemoryMode.AGENT_CONTROL)
                .toolkit(toolkit)
                .toolExecutionContext(createToolCtx())
                .skillBox(skillBox)
                .hooks(List.of(dynamicTimeInjectionHook, new AutoContextHook(), new PlanAwareThinkingHook(planNotebook, 2048), cliResultCompressHook, flightApiKeyHook, tuniuApiKeyHook, rghUserIsolationHook,
                        skillContentCollapseHook, sessionPersistenceHook, executionLoggerHook, toolCircuitBreakerHook,
                        progressNotifierHook, activeAgentPersistenceHook, searchResultCaptureHook,
                        tokenUsageHook, new PendingToolRecoveryHook()))
                .planNotebook(planNotebook)
                .toolExecutionConfig(ExecutionConfig.builder()
                        .timeout(Duration.ofMinutes(3))
                        .maxAttempts(TOOL_MAX_ATTEMPTS)
                        .initialBackoff(Duration.ofSeconds(TOOL_INITIAL_BACKOFF_SECONDS))
                        .retryOn(error -> error instanceof java.io.IOException)
                        .build())
                .sysPrompt(PromptLoader.loadStatic("itinerary-plan-agent-system.md"))
                .maxIters(MAX_ITERATIONS)
                .generateOptions(getEnableThinkingGenerateOptions(2048))
                .build();
        return agent;
    }

    private SkillBox buildPlanningSkillBox(Toolkit toolkit) {
        SkillBox skillBox = new SkillBox(toolkit);
        skillBox.registerSkill(skillRepository.getSkill("tuniu-cli"));
        skillBox.registerSkill(skillRepository.getSkill("html-plan"));
        // shell 命令白名单
        Set<String> allowedCommands = Set.of("curl", "npm", "npx", "tuniu", "rgh", "nohup", "sleep", "cat", "grep",
                "node", "date", "env", "which", "bash", "ls", "mkdir", "source", "echo");
        ShellCommandTool shellTool = new ShellCommandTool(
                null,
                allowedCommands,
                null);
        skillBox.codeExecution()
                .withShell(shellTool)
                .withRead()
                .withWrite()
                .enable();
        return skillBox;
    }
}
