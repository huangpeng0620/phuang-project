package com.phuang.agent.service;

import com.phuang.agent.registry.AgentExecutionRegistry;
import com.phuang.agent.session.AgentInterruptBroadcast;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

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
    private AgentExecutionRegistry executionRegistry;

    @Resource
    private AgentInterruptBroadcast agentInterruptBroadcast;

    /**
     * 创建新的 SseEmitter 实例（统一超时配置）
     */
    public SseEmitter createEmitter() {
        return new SseEmitter(SSE_EMITTER_TIMEOUT_MILLIS);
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
