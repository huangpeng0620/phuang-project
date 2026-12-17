package com.phuang.agent;

import io.agentscope.core.ReActAgent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

@Configuration("infoAgentConfiguration")
public class InfoAgent {

    /**
     * 信息查询 Agent 最大推理迭代次数
     */
    private static final int MAX_ITERATIONS = 5;

    @Bean(name = "infoAgent")
    @Scope("prototype")
    public ReActAgent build() {
        ReActAgent agent = ReActAgent.builder()
                .name("InfoAgent")
                .description("信息查询助手，负责查询差旅政策标准、目的地旅游景点、签证入境政策及通用公共信息")
                .maxIters(MAX_ITERATIONS)
                .build();
        return agent;
    }

}
