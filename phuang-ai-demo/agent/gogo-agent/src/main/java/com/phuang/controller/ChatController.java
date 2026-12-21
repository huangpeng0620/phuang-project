package com.phuang.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.phuang.agent.MasterAgent;
import com.phuang.agent.common.ContinuationSignals;
import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.AgentSessionContextHolder;
import com.phuang.agent.registry.AgentRegistry;
import com.phuang.agent.service.ChatAgentExecutor;
import com.phuang.agent.session.ActiveAgentSessionStore;
import com.phuang.agent.session.MultiIntentPlanSessionStore;
import com.phuang.bussiness.chat.model.ConversationView;
import com.phuang.bussiness.chat.model.MessageView;
import com.phuang.bussiness.chat.service.ChatHistoryService;
import com.phuang.model.request.ChatRequest;
import com.phuang.model.request.ChatRespondRequest;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * 聊天接口
 */
@Slf4j
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    @Resource
    private AgentRegistry agentRegistry;

    @Resource
    private ChatHistoryService chatHistoryService;

    @Resource
    private ChatAgentExecutor chatAgentExecutor;

    @Resource
    private ActiveAgentSessionStore activeAgentSessionStore;

    @Resource
    private MultiIntentPlanSessionStore multiIntentPlanSessionStore;

    // ===================== 核心聊天接口 =====================

    @PostMapping("/{sessionId}")
    @SaCheckLogin
    public SseEmitter chat(@PathVariable String sessionId, @RequestBody ChatRequest request) {
        String userId = StpUtil.getLoginIdAsString();
        AgentSessionContext sessionCtx = new AgentSessionContext(userId, sessionId);
        AgentSessionContextHolder.set(sessionCtx);
        try {
            String message = request.getMessage() != null ? request.getMessage() : "";
            log.info("[CHAT] 收到请求 sessionId={}, userId={}, messageLength={}", sessionId, userId, message.length());

            //持久化用户消息
            chatHistoryService.saveUserMessage(sessionId, userId, message);

            /**
             * 优雅中断本节点及集群中可能残留的同一 session 执行流
             * 即收到新消息时,通知同一个聊天会话里还在运行的上一轮 Agent 停下来
             */
            chatAgentExecutor.interruptPrevious(sessionId);

            Msg msg = Msg.builder()
                    .role(MsgRole.USER)
                    .name("user")
                    .content(TextBlock.builder().text(message).build())
                    .metadata(Map.of("sessionId", sessionId, "userId", userId))
                    .build();
            List<Msg> inputMessages = List.of(msg);
            SseEmitter emitter = chatAgentExecutor.createEmitter();

            /**
             * 判断当前会话是否存在活跃的 agent 和用户输入是否是继续信号
             */
            String activeAgent = activeAgentSessionStore.getActiveAgent(sessionId);
            if (isContinuation(message)) {
                /**
                 * 若当前是多意图计划,则不能用「上次活跃的子智能体」续跑,因为计划挂在 MasterAgent 上,被子智能体截获后剩余子任务不会再执行, finish_plan 也永远调不到
                 */
                if (multiIntentPlanSessionStore.hasOngoingPlan(sessionId)) {
                    Agent masterAgent = agentRegistry.getAgent(MasterAgent.NAME);
                    if (masterAgent != null) {
                        log.info("[CHAT] 会话 {} 存在未结束的多意图计划，继续信号交由 MasterAgent 续跑", sessionId);
                        chatAgentExecutor.executeAgent(masterAgent, inputMessages, message, emitter, sessionCtx);
                        return emitter;
                    }
                }
                if (activeAgent != null) {
                    Agent targetAgent = agentRegistry.getAgent(activeAgent);
                    chatAgentExecutor.executeAgent(targetAgent, inputMessages, message, emitter, sessionCtx);
                    return emitter;
                }
            }

            // 新会话、切换话题或未命中 continuation: 由 MasterAgent 协调
            log.info("[CHAT] 会话 {} 由 MasterAgent 进行协调", sessionId);
            chatAgentExecutor.executeAgent(null, inputMessages, message, emitter, sessionCtx);
            return emitter;
        } finally {
            AgentSessionContextHolder.clear();
        }
    }

    /**
     * 打断当前 session 正在执行的 Agent 回复
     */
    @PostMapping("/{sessionId}/interrupt")
    @SaCheckLogin
    public ResponseEntity<Map<String, Object>> interrupt(@PathVariable String sessionId) {
        String userId = StpUtil.getLoginIdAsString();
        log.info("[CHAT] 收到打断请求 sessionId={}, userId={}", sessionId, userId);
        boolean interrupted = chatAgentExecutor.interrupt(sessionId);
        return ResponseEntity.ok(Map.of("interrupted", interrupted));
    }

    /**
     * HITL 交互卡片的提交接口
     * 用户回复 Agent 主动提问（Tool Suspend 恢复）
     */
    @PostMapping("/respond")
    @SaCheckLogin
    public SseEmitter respond(@RequestBody ChatRespondRequest request) {
        String userId = StpUtil.getLoginIdAsString();
        String sessionId = request.getSessionId();
        AgentSessionContext sessionCtx = new AgentSessionContext(userId, sessionId);
        AgentSessionContextHolder.set(sessionCtx);
        log.info("[CHAT] 收到用户回复 sessionId={}, userId={}, toolUseId={}", sessionId, userId, request.getToolUseId());
        try {
            return chatAgentExecutor.resume(sessionCtx, request.getToolUseId(), request.getResponse());
        } finally {
            // 同 chat(): Tomcat 线程复用，返回前必须清理，避免残留上下文被后续请求继承
            AgentSessionContextHolder.clear();
        }
    }

    // ===================== 会话管理接口 =====================

    /**
     * 获取当前登录用户的所有历史会话
     */
    @GetMapping("/conversations")
    @SaCheckLogin
    public List<ConversationView> listConversations() {
        String userId = StpUtil.getLoginIdAsString();
        return chatHistoryService.listConversations(userId);
    }

    /**
     * 获取指定会话的历史消息
     */
    @GetMapping("/{sessionId}/messages")
    @SaCheckLogin
    public List<MessageView> listMessages(@PathVariable String sessionId) {
        String userId = StpUtil.getLoginIdAsString();
        return chatHistoryService.listMessages(sessionId, userId);
    }

    /**
     * 删除指定会话及其消息
     */
    @DeleteMapping("/{sessionId}")
    @SaCheckLogin
    public ResponseEntity<Map<String, Object>> deleteConversation(@PathVariable String sessionId) {
        String userId = StpUtil.getLoginIdAsString();
        chatHistoryService.deleteConversation(sessionId, userId);
        return ResponseEntity.ok(Map.of("deleted", true));
    }

    private record UpdateTitleRequest(String title) {
    }

    /**
     * 更新会话标题
     */
    @PutMapping("/{sessionId}/title")
    @SaCheckLogin
    public ResponseEntity<Map<String, Object>> updateTitle(@PathVariable String sessionId,
                                                           @RequestBody UpdateTitleRequest request) {
        String userId = StpUtil.getLoginIdAsString();
        chatHistoryService.updateTitle(sessionId, userId, request.title());
        return ResponseEntity.ok(Map.of("updated", true));
    }

    private record FeedbackRequest(String feedback) {
    }

    /**
     * 提交/更新对某条 AI 回复的用户反馈（点赞 / 点踩 / 取消）
     */
    @PutMapping("/{sessionId}/messages/{messageId}/feedback")
    @SaCheckLogin
    public ResponseEntity<Map<String, Object>> updateFeedback(@PathVariable String sessionId,
                                                              @PathVariable String messageId,
                                                              @RequestBody(required = false) FeedbackRequest request) {
        String userId = StpUtil.getLoginIdAsString();
        String feedback = request == null ? null : request.feedback();
        chatHistoryService.updateFeedback(messageId, userId, feedback);
        log.info("[CHAT] 更新消息反馈 sessionId={}, messageId={}, userId={}, feedback={}", sessionId, messageId, userId, feedback);
        return ResponseEntity.ok(Map.of("updated", true));
    }

    // ===================== 辅助方法 =====================

    private boolean isContinuation(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String lower = message.toLowerCase();

        return ContinuationSignals.ALL.stream().anyMatch(lower::equals);
    }
}
