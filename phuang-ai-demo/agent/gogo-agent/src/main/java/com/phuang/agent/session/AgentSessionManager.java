package com.phuang.agent.session;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.RemovalCause;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Agent 会话本地缓存管理器
 * 使用场景: Agent 调用 ask_user 暂停后, 用于同节点续跑的本地缓存 (Caffeine 是每个节点自己的 JVM 本地缓存)
 *  - 使用 Caffeine 按 sessionId 保存 AgentSession, 其中包含 Agent 实例和正在等待回复的 pendingToolUseId
 */
@Slf4j
@Component
public class AgentSessionManager {

    /**
     * 最大缓存会话数
     */
    private static final int MAX_SIZE = 1024;

    /**
     * 最后一次访问后过期时间（分钟）
     */
    private static final int EXPIRE_AFTER_ACCESS_MINUTES = 30;

    private final Cache<String, AgentSession> bySessionId;

    public AgentSessionManager() {
        this.bySessionId = Caffeine.newBuilder()
                .maximumSize(MAX_SIZE)
                .expireAfterAccess(Duration.ofMinutes(EXPIRE_AFTER_ACCESS_MINUTES))
                .removalListener((String key, AgentSession value, RemovalCause cause) -> {
                    if (cause != RemovalCause.EXPLICIT && cause != RemovalCause.REPLACED) {
                        log.info("[AgentSessionManager] 会话自动淘汰: sessionId={}, cause={}", key, cause);
                    }
                })
                .build();
    }

    public void register(AgentSession session) {
        bySessionId.put(session.getSessionId(), session);
    }

    public AgentSession getBySessionId(String sessionId) {
        return bySessionId.getIfPresent(sessionId);
    }

    public void remove(String sessionId) {
        bySessionId.invalidate(sessionId);
    }
}
