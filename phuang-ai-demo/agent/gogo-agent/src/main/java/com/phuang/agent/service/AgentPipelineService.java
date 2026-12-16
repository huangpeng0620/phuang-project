package com.phuang.agent.service;

import com.phuang.bussiness.chat.entity.ChatMessage;
import com.phuang.bussiness.chat.service.ChatHistoryService;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * @author huangpeng
 * @description AgentPipelineService
 * @since 2026/12/12
 */
@Slf4j
@Service
public class AgentPipelineService {

    /**
     * 问题改写智能体加载最近多少条 chat_message 作为上下文
     */
    private static final int RECENT_MESSAGE_LIMIT = 10;

    @Resource
    private ChatHistoryService chatHistoryService;


    /**
     * 为问题改写智能体构建输入: 从 chat_message 表加载最近 N 条跨 Agent 对话历史，转换为 Msg 并拼接到本轮用户输入之前。
     *
     * <p>
     *     chat_message 由 ChatController 在请求入口统一写入，包含所有角色（user / agent / system）的消息，天然完整。首次对话时无历史记录，仅传入本轮用户输入。
     * </p>
     *
     * @param sessionId     会话 ID
     * @return 拼接了历史上下文的消息列表
     */
    private List<Msg> buildRewriteInput(String sessionId) {
        List<Msg> messages = new ArrayList<>();
        try {
            // 因为当前轮用户的输入，在 chatController 里面已经保存到 chat_message 表，所以这里需要加1，保证能查询到历史的 RECENT_MESSAGE_LIMIT 条记录
            List<ChatMessage> history = chatHistoryService.findRecentMessages(sessionId, RECENT_MESSAGE_LIMIT + 1);
            if (!history.isEmpty()) {
                log.debug("[PIPELINE] 已加载 {} 条 chat_message 历史用于问题改写 sessionId={}", history.size(), sessionId);
            }
            for (ChatMessage msg : history) {
                String content = msg.getContent();
                if (content == null || content.isBlank()) {
                    continue;
                }
                MsgRole role = "user".equalsIgnoreCase(msg.getRole().getValue()) ? MsgRole.USER : MsgRole.ASSISTANT;
                messages.add(Msg.builder()
                        .role(role)
                        .name("user".equalsIgnoreCase(msg.getRole().getValue()) ? "user" : "assistant")
                        .content(TextBlock.builder().text(content).build())
                        .build());
            }
        } catch (Exception e) {
            log.error("[PIPELINE] 加载 chat_message 历史失败，仅使用本轮输入 sessionId={}: {}", sessionId, e.getMessage());
        }
        return messages;
    }
}

