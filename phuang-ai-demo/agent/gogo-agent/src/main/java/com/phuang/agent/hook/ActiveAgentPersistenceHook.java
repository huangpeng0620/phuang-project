package com.phuang.agent.hook;

import io.agentscope.core.hook.Hook;
import io.agentscope.core.hook.HookEvent;
import reactor.core.publisher.Mono;

/**
 *
 * @author huangpeng
 * @description ActiveAgentPersistenceHook
 * @since 2026/12/16
 */

public class ActiveAgentPersistenceHook implements Hook {

    @Override
    public <T extends HookEvent> Mono<T> onEvent(T event) {
        return null;
    }
}
