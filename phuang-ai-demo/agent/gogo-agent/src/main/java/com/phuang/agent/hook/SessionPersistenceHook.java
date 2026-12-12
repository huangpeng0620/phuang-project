package com.phuang.agent.hook;

import io.agentscope.core.hook.Hook;
import io.agentscope.core.hook.HookEvent;
import io.agentscope.core.hook.PostCallEvent;
import io.agentscope.core.hook.PreCallEvent;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 *
 * @description 利用 AgentScope 框架原生 Session/Memory 机制实现多轮对话记忆持久化的 Hook
 * @author huangpeng
 * @since 2026/11/26
 */
@Slf4j
public class SessionPersistenceHook implements Hook {

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public <T extends HookEvent> Mono<T> onEvent(T event) {
        if (!(event instanceof PreCallEvent) && !(event instanceof PostCallEvent)) {
            return Mono.just(event);
        }


        return null;
    }
}
