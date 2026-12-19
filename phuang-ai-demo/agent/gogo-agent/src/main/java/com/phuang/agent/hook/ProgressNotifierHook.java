package com.phuang.agent.hook;

import io.agentscope.core.hook.Hook;
import io.agentscope.core.hook.HookEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * 向前端推送执行状态和改写结果
 */
@Slf4j
@Component
public class ProgressNotifierHook implements Hook {

    @Override
    public <T extends HookEvent> Mono<T> onEvent(T event) {
        return null;
    }
}
