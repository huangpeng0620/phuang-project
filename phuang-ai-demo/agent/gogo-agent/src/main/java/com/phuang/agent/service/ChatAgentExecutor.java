package com.phuang.agent.service;

import com.phuang.agent.IntentRecognitionAgent;
import com.phuang.agent.MasterAgent;
import com.phuang.agent.QueryRewritingAgent;
import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.SessionReactorContext;
import com.phuang.agent.registry.AgentExecutionRegistry;
import com.phuang.agent.registry.SseEmitterRegistry;
import com.phuang.agent.session.AgentInterruptBroadcast;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.message.Msg;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 聊天 Agent 执行器
 */
@Slf4j
@Service
public class ChatAgentExecutor {

    /**
     * SSE 连接超时时间（毫秒）- 30 分钟，覆盖最长规划任务
     */
    private static final long SSE_EMITTER_TIMEOUT_MILLIS = 1_800_000L;

    @Resource
    private SseEmitterRegistry emitterRegistry;

    @Resource
    private AgentExecutionRegistry executionRegistry;

    @Resource
    private AgentPipelineService agentPipelineService;

    @Resource
    private AgentInterruptBroadcast agentInterruptBroadcast;

    /**
     * 创建新的 SseEmitter 实例（统一超时配置）
     */
    public SseEmitter createEmitter() {
        return new SseEmitter(SSE_EMITTER_TIMEOUT_MILLIS);
    }

    /**
     * 执行 Agent 并将结果通过 SSE 流推送给前端
     *
     * @param agent         目标 Agent (null 表示走完整 Pipeline 由 MasterAgent 协调, 可以是 {@link ReActAgent}, 也可以是意图识别 / 问题改写这类流水线 Agent)
     * @param inputMessages 用户输入消息列表
     * @param latestUserText 用户最新输入文本（用于推荐问题生成）
     * @param emitter       SSE 发射器
     * @param sessionCtx    本次执行的会话上下文（与 Agent 工具持有的同一实例）
     */
    public void executeAgent(Agent agent, List<Msg> inputMessages,
                             String latestUserText,
                             SseEmitter emitter, AgentSessionContext sessionCtx) {
        String sessionId = sessionCtx.getSessionId();
        String userId = sessionCtx.getUserId();
        emitterRegistry.register(sessionId, emitter);
        long start = System.currentTimeMillis();
        AtomicBoolean suspended = new AtomicBoolean(false);
        AtomicReference<Msg> lastResult = new AtomicReference<>();
        AtomicReference<String> lastMaskedText = new AtomicReference<>();

        Mono<Msg> execution;
        if (agent == null) {
            execution = agentPipelineService.executeFullPipeline(inputMessages, sessionCtx);
        } else {
            log.info("[EXECUTOR] 会话 {} 命中 continuation 信号, 继续使用 Agent: {}", sessionId, agent.getName());
            if (Set.of(MasterAgent.NAME, QueryRewritingAgent.NAME, IntentRecognitionAgent.NAME).contains(agent.getName())) {
                execution = agentPipelineService.executePipeline(inputMessages, sessionCtx, agent.getName());
            } else {
                executionRegistry.register(sessionId, agent);
                execution = agent.call(inputMessages)
                        .doFinally(signal -> executionRegistry.remove(sessionId))
                        .contextWrite(SessionReactorContext.of(sessionCtx));
            }
        }
        //todo

    }

    /**
     * 中断指定 session 正在执行的 Agent
     *
     * <p>
     * 优先本地中断, 本地未命中时通过 Redis Pub/Sub 广播到其他节点,同时清理 pending tool 状态与本地 Agent 缓存
     * </p>
     *
     * @return true 表示中断指令已发出
     */
    public boolean interrupt(String sessionId) {
        boolean interrupted = agentInterruptBroadcast.interruptLocalSession(sessionId);
        if (!interrupted) {
            agentInterruptBroadcast.broadcastInterrupt(sessionId);
        }
        return true;
    }

    /**
     * 新请求到达前的预中断: 优雅停止本节点可能残留的同一 session 执行流, 并通过 Redis Pub/Sub 广播到其他节点
     */
    public void interruptPrevious(String sessionId) {
        executionRegistry.interruptLocal(sessionId);
        agentInterruptBroadcast.broadcastInterrupt(sessionId);
    }
}
