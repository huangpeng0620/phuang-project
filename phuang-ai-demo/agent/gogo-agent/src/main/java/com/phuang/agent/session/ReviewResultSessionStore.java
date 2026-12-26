package com.phuang.agent.session;

import com.phuang.agent.session.record.ReviewResultState;
import io.agentscope.core.session.Session;
import io.agentscope.core.state.SimpleSessionKey;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class ReviewResultSessionStore {

    private static final String REVIEW_RESULT_FIELD = "reviewResult";

    private static final String REVIEW_RESULT_SESSION_KEY_SUFFIX = ":review_result";

    @Resource
    private Session session;

    /**
     * 将审核报告 JSON 持久化到 Session
     *
     * @param sessionId       对话会话 ID
     * @param reviewResultJson 审核报告完整 JSON
     */
    public void save(String sessionId, String reviewResultJson) {
        try {
            session.save(buildSessionKey(sessionId), REVIEW_RESULT_FIELD, new ReviewResultState(reviewResultJson));
            log.debug("[ReviewResultStore] 已持久化审核结果, sessionId={}", sessionId);
        } catch (Exception e) {
            log.error("[ReviewResultStore] 持久化审核结果失败, sessionId={}", sessionId, e);
        }
    }

    /**
     * 从 Session 加载上一轮审核报告 JSON
     *
     * @param sessionId 对话会话 ID
     * @return 审核报告 JSON 字符串
     */
    public String load(String sessionId) {
        try {
            return session.get(buildSessionKey(sessionId), REVIEW_RESULT_FIELD, ReviewResultState.class)
                    .map(ReviewResultState::reviewResultJson)
                    .orElse(null);
        } catch (Exception e) {
            log.error("[ReviewResultStore] 加载审核结果失败, sessionId={}", sessionId, e);
            return null;
        }
    }

    /**
     * 清除 Session 中的审核结果
     *
     * @param sessionId 对话会话 ID
     */
    public void clear(String sessionId) {
        try {
            session.delete(buildSessionKey(sessionId));
            log.debug("[ReviewResultStore] 已清除审核结果, sessionId={}", sessionId);
        } catch (Exception e) {
            log.error("[ReviewResultStore] 清除审核结果失败, sessionId={}", sessionId, e);
        }
    }

    private SimpleSessionKey buildSessionKey(String sessionId) {
        return SimpleSessionKey.of(sessionId + REVIEW_RESULT_SESSION_KEY_SUFFIX);
    }
}
