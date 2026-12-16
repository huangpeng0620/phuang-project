package com.phuang.agent.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.intent.IntentRecognitionRouter;
import com.phuang.bussiness.chat.entity.ChatMessage;
import com.phuang.bussiness.chat.service.ChatHistoryService;
import com.phuang.bussiness.chat.service.ConversationTitleService;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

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

    @Resource
    private IntentRecognitionRouter intentRecognitionRouter;

    @Resource
    private ConversationTitleService conversationTitleService;

    /**
     * 执行完整流水线
     *
     * @param inputMessages 用户原始消息列表
     * @param sessionCtx    本次执行的会话上下文
     * @return MasterAgent 的最终回复
     */
    public Mono<Msg> executeFullPipeline(List<Msg> inputMessages, AgentSessionContext sessionCtx) {
        String sessionId = sessionCtx.getSessionId();
        String userId = sessionCtx.getUserId();
        String originalQuestion = extractLatestUserText(inputMessages);

        // 第一步: 先用原始问题做 L1/L2 快速意图识别（不触发 L3 LLM）
        return Mono.fromCallable(() -> intentRecognitionRouter.route(originalQuestion))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(fastHit -> {
                    if (fastHit.isPresent()) {
                        // L1/L2 命中: 无需问题改写，直接进入后续调度 todo 命中L1/L2 跳过改写存在问题!!!
                        String intentJson = JSON.toJSONString(fastHit.get().toJsonMap());
                        log.info("[PIPELINE] L1/L2 命中，跳过问题改写，直接调度: {}", intentJson);
                        // 异步更新对话标题
                        conversationTitleService.updateTitleAsync(sessionId, userId, originalQuestion, intentJson);
                        return dispatchByIntent(intentJson, inputMessages, originalQuestion, sessionCtx);
                    }
                    // L1/L2 未命中: 先做问题改写, 再重新走 L1/L2/L3 及后续流程
                    log.info("[PIPELINE] L1/L2 未命中，进入问题改写后重新识别流程");
                    return rewriteThenRecognizeAndDispatch(inputMessages, sessionCtx);
                })
                .doFinally(signal -> executionRegistry.remove(sessionId))
                .contextWrite(SessionReactorContext.of(sessionCtx));
    }

    /**
     * L1/L2 未命中时的降级流程：问题改写（QueryRewritingAgent）→ 重新意图识别
     * （IntentRecognitionAgent，此时走完整 L1/L2/L3）→ 调度。
     */
    private Mono<Msg> rewriteThenRecognizeAndDispatch(List<Msg> inputMessages, AgentSessionContext sessionCtx) {

    }

    /**
     * 从消息列表中提取最新一条用户消息的文本内容
     */
    private String extractLatestUserText(List<Msg> messages) {
        if (messages == null || messages.isEmpty()) {
            return "";
        }
        for (int i = messages.size() - 1; i >= 0; i--) {
            Msg msg = messages.get(i);
            if (msg.getRole() == MsgRole.USER) {
                String text = msg.getTextContent();
                return text != null ? text.trim() : "";
            }
        }
        String fallback = messages.getLast().getTextContent();
        return fallback != null ? fallback.trim() : "";
    }

    /**
     * 为问题改写智能体构建输入: 从 chat_message 表加载最近 N 条跨 Agent 对话历史，转换为 Msg 并拼接到本轮用户输入之前
     *
     * @param sessionId 会话 ID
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

    /**
     * 从 QueryRewritingAgent 的输出结果中中提取改写后的问题 - rewritten_question
     * <p>
     * 如果解析失败,回退到使用原始文本
     * </P>
     */
    private String parseRewrittenQuestion(String text) {
        try {
            String json = extractJsonBlock(text);
            if (json.isBlank()) {
                return text != null ? text.trim() : "";
            }
            JSONObject obj = JSON.parseObject(json);
            String rewritten = obj.getString("rewritten_question");
            if (rewritten != null && !rewritten.isBlank()) {
                return rewritten.trim();
            }
        } catch (Exception e) {
            log.error("[PIPELINE] 解析改写结果失败，使用原始文本: {}", e.getMessage());
        }
        return text != null ? text.trim() : "";
    }

    /**
     * 从可能包含 markdown 代码块的文本中提取 JSON 对象字符串
     */
    private String extractJsonBlock(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int start = trimmed.indexOf('{');
            int end = trimmed.lastIndexOf('}');
            if (start >= 0 && end > start) {
                return trimmed.substring(start, end + 1);
            }
        }
        return trimmed;
    }

}

