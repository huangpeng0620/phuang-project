package com.phuang.agent.registry;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 维护 sessionId → SseEmitter 的映射, 供 ProgressNotifierHook 在 Agent 执行过程中实时向前端推送进度事件
 */
@Slf4j
@Component
public class SseEmitterRegistry {

    private final Map<String, SseEmitter> emitters = new ConcurrentHashMap<>();

    /**
     * 注册一个 SseEmitter，并绑定完成/超时/异常回调自动清除
     *
     * <p>
     *     回调使用 {@code remove(sessionId, emitter)} 进行 identity 校验,确保仅移除自身，避免旧 emitter 的延迟回调误删已被 resume 替换的新 emitter
     * </p>
     */
    public void register(String sessionId, SseEmitter emitter) {
        emitters.put(sessionId, emitter);
        emitter.onCompletion(() -> {
            if (emitters.remove(sessionId, emitter)) {
                log.info("[SSE_REGISTRY] session={} emitter 已完成并移除", sessionId);
            }
        });
        emitter.onTimeout(() -> {
            if (emitters.remove(sessionId, emitter)) {
                log.info("[SSE_REGISTRY] session={} emitter 超时并移除（Agent 可能仍在运行，请检查超时配置）", sessionId);
            }
        });
        emitter.onError(e -> {
            if (emitters.remove(sessionId, emitter)) {
                log.info("[SSE_REGISTRY] session={} emitter 异常并移除: {}", sessionId, e.getMessage());
            }
        });
        log.info("[SSE_REGISTRY] session={} emitter 已注册", sessionId);
    }

    /**
     * 获取当前 session 对应的 SseEmitter，若不存在返回 null
     */
    public SseEmitter get(String sessionId) {
        return emitters.get(sessionId);
    }

    /**
     * 手动移除（一般由回调自动处理，备用）
     */
    public void remove(String sessionId) {
        emitters.remove(sessionId);
    }
}
