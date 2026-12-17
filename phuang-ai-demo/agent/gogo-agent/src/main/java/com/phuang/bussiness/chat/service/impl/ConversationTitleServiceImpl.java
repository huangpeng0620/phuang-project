package com.phuang.bussiness.chat.service.impl;

import ch.qos.logback.core.util.StringUtil;
import com.phuang.agent.common.PromptLoader;
import com.phuang.bussiness.chat.entity.ChatConversation;
import com.phuang.bussiness.chat.mapper.ChatConversationMapper;
import com.phuang.bussiness.chat.service.ChatHistoryService;
import com.phuang.bussiness.chat.service.ConversationTitleService;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.Model;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * 对话标题生成服务
 *
 * @author huangpeng
 */
@Slf4j
@Service
public class ConversationTitleServiceImpl implements ConversationTitleService {


    private static final int MAX_TITLE_LENGTH = 24;
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    @Autowired
    @Qualifier("fastModel")
    private Model fastModel;

    @Resource
    private ChatConversationMapper chatConversationMapper;

    @Resource
    private ChatHistoryService chatHistoryService;

    /**
     * 根据用户问题与意图识别结果异步生成并更新会话标题
     *
     * @param sessionId    会话 ID
     * @param userId       用户 ID
     * @param userQuestion 用户问题（改写后或原始）
     * @param intentJson   意图识别结果 JSON
     */
    @Override
    @Async("titleTaskExecutor")
    public void updateTitleAsync(String sessionId, String userId, String userQuestion, String intentJson) {
        if (userQuestion == null || userQuestion.isBlank()) {
            return;
        }

        try {
            Optional<ChatConversation> optional = Optional.ofNullable(chatConversationMapper.selectById(sessionId));
            if (optional.isEmpty()) {
                log.info("[TITLE] 会话尚未持久化，跳过标题更新 sessionId={}", sessionId);
                return;
            }
            ChatConversation conversation = optional.get();
            if (StringUtil.notNullNorEmpty(conversation.getTitle()) && !conversation.getTitle().equals(ChatHistoryServiceImpl.DEFAULT_TITLE)) {
                log.info("[TITLE] 会话标题已存在，跳过标题更新 sessionId={}", sessionId);
                return;
            }
            String title = generateTitle(userQuestion, intentJson);
            if (title == null || title.isBlank()) {
                return;
            }

            if (title.equals(conversation.getTitle())) {
                log.info("[TITLE] 标题无变化，跳过更新 sessionId={}", sessionId);
                return;
            }
            chatHistoryService.updateTitle(sessionId, userId, title);
            log.info("[TITLE] 已更新会话标题 sessionId={}, title={}", sessionId, title);
        } catch (Exception e) {
            log.error("[TITLE] 生成或更新会话标题失败 sessionId={}: {}", sessionId, e.getMessage());
        }
    }

    private String generateTitle(String userQuestion, String intentJson) {
        String systemPrompt = PromptLoader.load("conversation-title-agent-system.md");
        String prompt = String.format("用户问题：%s\n意图识别结果：%s\n请生成标题：",
                userQuestion.trim(), intentJson == null ? "" : intentJson.trim());

        List<Msg> messages = List.of(Msg.builder()
                        .role(MsgRole.SYSTEM)
                        .name("system")
                        .content(TextBlock.builder().text(systemPrompt).build())
                        .build(),
                Msg.builder()
                        .role(MsgRole.USER)
                        .name("user")
                        .content(TextBlock.builder().text(prompt).build())
                        .build());

        List<ChatResponse> responses = fastModel.stream(messages, null, null).collectList().block(TIMEOUT);
        if (responses == null || responses.isEmpty()) {
            return null;
        }
        return cleanTitle(extractText(responses));
    }

    /**
     * 将流式 ChatResponse 中的所有 TextBlock 文本按顺序拼接为完整字符串
     */
    private static String extractText(List<ChatResponse> responses) {
        StringBuilder sb = new StringBuilder();
        for (ChatResponse response : responses) {
            List<ContentBlock> blocks = response.getContent();
            if (blocks == null) {
                continue;
            }
            for (ContentBlock block : blocks) {
                if (block instanceof TextBlock textBlock) {
                    sb.append(textBlock.getText());
                }
            }
        }
        return sb.toString();
    }

    private String cleanTitle(String text) {
        if (text == null) {
            return null;
        }
        String title = text.trim()
                .replaceAll("^['\"`]+", "")
                .replaceAll("['\"`]+$", "")
                .trim();
        if (title.length() > MAX_TITLE_LENGTH) {
            title = title.substring(0, MAX_TITLE_LENGTH);
        }
        return title;
    }
}
