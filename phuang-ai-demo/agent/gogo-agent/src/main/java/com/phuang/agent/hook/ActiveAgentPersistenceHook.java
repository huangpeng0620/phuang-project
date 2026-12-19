package com.phuang.agent.hook;

import com.phuang.agent.MasterAgent;
import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.SessionReactorContext;
import com.phuang.agent.session.ActiveAgentSessionStore;
import io.agentscope.core.hook.Hook;
import io.agentscope.core.hook.HookEvent;
import io.agentscope.core.hook.PreReasoningEvent;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/**
 * 在对应的推理事件触发时记录活跃 Agent
 */
@Slf4j
@Component
public class ActiveAgentPersistenceHook implements Hook {

    @Resource
    private ActiveAgentSessionStore activeAgentSessionStore;

    @Override
    public <T extends HookEvent> Mono<T> onEvent(T event) {
        if (!(event instanceof PreReasoningEvent)) {
            return Mono.just(event);
        }

        return Mono.deferContextual(ctx -> {

            AgentSessionContext sessionCtx = SessionReactorContext.from(ctx);
            if (sessionCtx == null) {
                log.info("[ActiveAgentPersistence]  未从 ReactorContext 中提取到会话上下文，跳过活跃 Agent 记录");
                return Mono.just(event);
            }
            String sessionId = sessionCtx.getSessionId();
            String agentName = event.getAgent() != null ? event.getAgent().getName() : null;

            if (!Objects.equals(agentName, MasterAgent.NAME)) {
                activeAgentSessionStore.setActiveAgent(sessionId, agentName);
                log.info("[ActiveAgentPersistence] session={} 活跃 Agent 已切换为 {}", sessionId, agentName);
            }
            return Mono.just(event);
        });
    }
}
