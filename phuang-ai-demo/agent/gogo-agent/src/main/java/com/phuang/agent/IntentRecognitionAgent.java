package com.phuang.agent;

import com.alibaba.fastjson2.JSON;
import com.phuang.agent.common.PromptLoader;
import com.phuang.agent.hook.ActiveAgentPersistenceHook;
import com.phuang.agent.hook.AgentExecutionLoggerHook;
import com.phuang.agent.hook.ProgressNotifierHook;
import com.phuang.agent.intent.IntentRecognitionResult;
import com.phuang.agent.intent.IntentRecognitionRouter;
import io.agentscope.core.agent.AgentBase;
import io.agentscope.core.interruption.InterruptContext;
import io.agentscope.core.message.*;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.Model;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 *
 * @author huangpeng
 * @description 意图识别智能体
 * @since 2026/12/12
 */
@Slf4j
@Component("intentRecognitionAgent")
@Scope("prototype")
public class IntentRecognitionAgent extends AgentBase {

    public static final String NAME = "IntentRecognitionAgent";

    private final Model stableModel;

    private final IntentRecognitionRouter router;

    public IntentRecognitionAgent(@Qualifier("stableModel") Model stableModel,
                                  IntentRecognitionRouter router,
                                  AgentExecutionLoggerHook executionLoggerHook,
                                  ProgressNotifierHook progressNotifierHook,
                                  ActiveAgentPersistenceHook activeAgentPersistenceHook) {
        super(NAME, "差旅对话意图识别与路由决策（L1/L2/L3 三层）", true,
                List.of(executionLoggerHook, progressNotifierHook, activeAgentPersistenceHook));
        this.stableModel = stableModel;
        this.router = router;
    }

    @Override
    protected Mono<Msg> doCall(List<Msg> msgs) {
        String question = extractLatestUserText(msgs);
        if (question != null && !question.isBlank()) {
            Optional<IntentRecognitionResult> hit = router.route(question);
            if (hit.isPresent()) {
                IntentRecognitionResult result = hit.get();
                String json = JSON.toJSONString(result.toJsonMap());
                log.debug("[INTENT_RECOGNITION] 命中快路径，source={} intent={} cost_layer_skip=true", result.getSource(), result.getPrimaryIntent());
                Msg response = Msg.builder()
                        .name(NAME)
                        .role(MsgRole.ASSISTANT)
                        .content(TextBlock.builder().text(json).build())
                        .build();
                return Mono.just(response);
            }
        }

        // L1/L2 未命中（或空输入）--->   走 L3 LLM 兜底
        log.debug("[INTENT_RECOGNITION] L1/L2 未命中，转交 L3 LLM 兜底");
        return callLlmFallback(msgs);
    }

    /**
     * L3 兜底：直接调用大模型完成一次意图识别
     * <p>
     * 意图识别无需工具调用、无需多轮推理，故不经过 ReActAgent，直接在系统提示词后拼接输入消息，通过 {@link Model#stream} 发起单次请求并聚合文本作为结果 JSON。
     * </p>
     */
    private Mono<Msg> callLlmFallback(List<Msg> msgs) {
        List<Msg> messages = new ArrayList<>();
        messages.add(Msg.builder()
                .role(MsgRole.SYSTEM)
                .name("system")
                .content(TextBlock.builder().text(PromptLoader.load("intent-recognition-agent-system.md")).build())
                .build());
        if (msgs != null) {
            messages.addAll(msgs);
        }

        return checkInterruptedAsync()
                .then(stableModel.stream(messages, null, null)
                        .concatMap(chunk -> checkInterruptedAsync().thenReturn(chunk))
                        .collectList())
                .flatMap(responses -> checkInterruptedAsync().thenReturn(responses))
                .map(responses -> Msg.builder()
                        .name(NAME)
                        .role(MsgRole.ASSISTANT)
                        .content(TextBlock.builder().text(extractText(responses)).build())
                        .build());
    }

    /**
     * 将流式 {@link ChatResponse} 中的所有 TextBlock 文本按顺序拼接为完整字符串
     */
    private static String extractText(List<ChatResponse> responses) {
        if (responses == null || responses.isEmpty()) {
            return "";
        }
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

    /**
     * 从输入消息中提取最新一条 USER 消息的文本
     */
    private static String extractLatestUserText(List<Msg> msgs) {
        if (CollectionUtils.isEmpty(msgs)) {
            return "";
        }
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Msg m = msgs.get(i);
            if (m.getRole() == MsgRole.USER) {
                String t = m.getTextContent();
                if (t != null) {
                    return t.trim();
                }
            }
        }
        // 兜底：取最后一条消息
        String t = msgs.get(msgs.size() - 1).getTextContent();
        return t == null ? "" : t.trim();
    }

    @Override
    protected Mono<Msg> handleInterrupt(InterruptContext context, Msg... originalArgs) {
        // 单轮 LLM 调用无内部循环可续跑，被中断时直接返回中文中断提示
        return Mono.just(Msg.builder()
                .name(NAME)
                .role(MsgRole.ASSISTANT)
                .content(TextBlock.builder().text("已停止意图识别").build())
                .generateReason(GenerateReason.INTERRUPTED)
                .build());
    }
}
