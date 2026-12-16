package com.phuang.agent;

import com.phuang.agent.common.PromptLoader;
import com.phuang.agent.hook.ActiveAgentPersistenceHook;
import com.phuang.agent.hook.AgentExecutionLoggerHook;
import com.phuang.agent.hook.ProgressNotifierHook;
import io.agentscope.core.agent.AgentBase;
import io.agentscope.core.interruption.InterruptContext;
import io.agentscope.core.message.*;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.Model;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;

/**
 * @description 问题改写智能体
 * <p>
 * 核心作用: 结合多轮对话历史，将用户当前不完整或存在错别字、存在指代或省略的表达, 转换为一条语义相对完整、可以独立理解的问题，供后续意图识别和任务调度使用。
 * 核心设计点:
 * 1. 当前agent负责的比较简单,只需要完成一次大模型推理,因此只需继承 AgentBase 接口;
 * 2. 使用 prototype 作用域,即当前 Bean 开启多例模式,每次通过 Spring 容器获取这个 Agent,都会创建新的实例,主要是为了隔离不同调用之间的执行状态，尤其是 Agent 的中断状态;
 * <p>
 * 后面的意图识别 Agent 只接收到改写后的问题, 历史信息能否传递到意图识别阶段,完全依赖这一次改写的质量
 * </p>
 */
@Slf4j
@Component("queryRewritingAgent")
@Scope("prototype")
public class QueryRewritingAgent extends AgentBase {

    public static final String NAME = "QueryRewritingAgent";

    private final Model stableModel;

    private final String sysPrompt;

    public QueryRewritingAgent(@Qualifier("stableModel") Model stableModel,
                               AgentExecutionLoggerHook executionLoggerHook,
                               ProgressNotifierHook progressNotifierHook,
                               ActiveAgentPersistenceHook activeAgentPersistenceHook) {
        super(NAME, "多轮对话用户问题改写与指代消除", true,
                List.of(executionLoggerHook, progressNotifierHook, activeAgentPersistenceHook));
        this.stableModel = stableModel;
        this.sysPrompt = PromptLoader.load("query-rewriting-agent-system.md");
    }

    @Override
    protected Mono<Msg> doCall(List<Msg> msgs) {
        List<Msg> messages = new ArrayList<>();
        messages.add(Msg.builder()
                .role(MsgRole.SYSTEM)
                .name("system")
                .content(TextBlock.builder().text(sysPrompt).build())
                .build());
        if (msgs != null) {
            messages.addAll(msgs);
        }

        return checkInterruptedAsync()  //检查当前任务是否已经被中断
                .then(stableModel.stream(messages, null, null) // 发起一次流式大模型请求
                        .concatMap(chunk -> checkInterruptedAsync().thenReturn(chunk)) //按顺序处理返回的数据块，并检查中断
                        .collectList()) // 收集全部响应数据块
                .flatMap(responses -> checkInterruptedAsync().thenReturn(responses))
                .map(responses -> Msg.builder()
                        .name(NAME)
                        .role(MsgRole.ASSISTANT)
                        .content(TextBlock.builder().text(extractText(responses)).build())
                        .build());
    }

    /**
     * 改写过程中, doCall() 在调用模型前和接收流式响应时用 checkInterruptedAsync() 检查中断标记,
     * 检查到中断时，父类 AgentBase 捕获中断异常, 将会调用这个 handleInterrupt()
     */
    @Override
    protected Mono<Msg> handleInterrupt(InterruptContext context, Msg... originalArgs) {
        return Mono.just(Msg.builder()
                .name(NAME)
                .role(MsgRole.ASSISTANT)
                .content(TextBlock.builder().text("已停止问题改写").build())
                .generateReason(GenerateReason.INTERRUPTED)
                .build());
    }

    @Override
    protected Mono<Void> doObserve(Msg msg) {
        return Mono.empty();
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
}
