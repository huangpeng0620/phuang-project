package com.phuang.bussiness.chat.service;

/**
 *
 * @author huangpeng
 * @description ConversationTitleService
 * @since 2026/12/16
 */

public interface ConversationTitleService {

    void updateTitleAsync(String sessionId, String userId, String userQuestion, String intentJson);
}
