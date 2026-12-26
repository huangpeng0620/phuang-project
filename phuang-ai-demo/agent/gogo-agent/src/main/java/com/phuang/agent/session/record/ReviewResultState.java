package com.phuang.agent.session.record;

import io.agentscope.core.state.State;

/**
 * 行程审核结果的持久化状态
 */
public record ReviewResultState(String reviewResultJson) implements State {
}
