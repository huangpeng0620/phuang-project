package com.phuang.agent.hook;

import io.agentscope.core.hook.Hook;
import io.agentscope.core.hook.HookEvent;
import reactor.core.publisher.Mono;

/**
 * 在对应的推理事件触发时记录活跃 Agent
 */
public class ActiveAgentPersistenceHook implements Hook {

    @Override
    public <T extends HookEvent> Mono<T> onEvent(T event) {
        return null;
    }
}
