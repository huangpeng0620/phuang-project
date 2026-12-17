package com.phuang.agent.service;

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

    /**
     * 创建新的 SseEmitter 实例（统一超时配置）。
     */
    public SseEmitter createEmitter() {
        return new SseEmitter(SSE_EMITTER_TIMEOUT_MILLIS);
    }
}
