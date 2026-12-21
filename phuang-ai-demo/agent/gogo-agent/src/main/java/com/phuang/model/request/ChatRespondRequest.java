package com.phuang.model.request;

import lombok.Data;

/**
 * 用户回复 Agent 主动提问的请求体
 */
@Data
public class ChatRespondRequest {

    private String sessionId;

    private String toolUseId;

    private Object response;
}
