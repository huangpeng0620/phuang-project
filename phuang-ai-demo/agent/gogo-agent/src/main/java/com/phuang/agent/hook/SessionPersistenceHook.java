package com.phuang.agent.hook;

import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.SessionReactorContext;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.hook.Hook;
import io.agentscope.core.hook.HookEvent;
import io.agentscope.core.hook.PostCallEvent;
import io.agentscope.core.hook.PreCallEvent;
import io.agentscope.core.memory.Memory;
import io.agentscope.core.session.Session;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * 利用 AgentScope 框架原生 Session/Memory 机制实现多轮对话记忆持久化的 Hook
 * 核心作用: 负责在 ReActAgent 调用前恢复会话状态, 在调用结束后保存状态, 这样即使下一轮重新创建了 Agent, 它也能接着之前的对话和任务往下执行
 */
@Slf4j
@Component
public class SessionPersistenceHook implements Hook {

    @Resource
    private Session session;

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public <T extends HookEvent> Mono<T> onEvent(T event) {
        if (!(event instanceof PreCallEvent) && !(event instanceof PostCallEvent)) {
            return Mono.just(event);
        }

        return Mono.deferContextual(ctx -> {
            AgentSessionContext sessionCtx = SessionReactorContext.from(ctx);
            if (sessionCtx == null) {
                log.debug("[SessionPersistence] 未从 ReactorContext 中提取到会话上下文，跳过对话记忆持久化");
                return Mono.just(event);
            }
            String sessionId = sessionCtx.getSessionId();
            String agentName = event.getAgent() != null ? event.getAgent().getName() : null;
            if (agentName == null) {
                return Mono.just(event);
            }
            // Session Key = "sessionId:agentName", 保证不同会话、不同 Agent 状态隔离
            String sessionKey = sessionId + ":" + agentName;

            /**
             * 为了恢复 HITL 场景中被 ToolSuspendException 暂停的 Agent, 需要保留内存中已有的 pending tool 状态
             * - resuming 为 true 时,表示当前 agent 是从本地缓存中恢复而来,未重建 agent,直接复用已有内存,可跳过 Session 加载
             * - resuming 为 false 时, 表示当前 agent 是从 session 中重建而来, 需要加载会话记忆
             */
            boolean resuming = SessionReactorContext.isResuming(ctx);
            return persistReActAgent(event, (ReActAgent) event.getAgent(), sessionKey,
                    sessionId, agentName, resuming, sessionCtx).thenReturn(event);
        });
    }

    /**
     * ReActAgent（持有 {@link Memory}）的 Session 持久化：沿用 StateModule 原生 saveTo/loadIfExists。
     */
    private Mono<Void> persistReActAgent(HookEvent event, ReActAgent reActAgent, String sessionKey,
                                         String sessionId, String agentName, boolean resuming,
                                         AgentSessionContext sessionCtx) {
        if (event instanceof PreCallEvent) {
            if (resuming) {
                log.info("[SessionPersistence] 恢复暂停 Agent，跳过历史记忆加载: sessionId={}, agent={}", sessionId, agentName);
            } else if (sessionCtx.isAgentStatePrepared()) {
                log.info("[SessionPersistence] Agent 状态已由流水线恢复，跳过重复加载: sessionId={}, agent={}", sessionId, agentName);
            } else {
                // 加载上一轮历史记忆（首次请求时 Session 不存在，loadIfExists 直接跳过）
                boolean loaded = reActAgent.loadIfExists(session, sessionKey);
                if (loaded) {
                    log.info("[SessionPersistence] 已加载历史记忆: sessionId={}, agent={}", sessionId, agentName);
                }
            }
        } else {
            reActAgent.saveTo(session, sessionKey);
            log.info("[SessionPersistence] 已保存对话记忆: sessionId={}, agent={}", sessionId, agentName);
        }
        return Mono.empty();
    }
}
