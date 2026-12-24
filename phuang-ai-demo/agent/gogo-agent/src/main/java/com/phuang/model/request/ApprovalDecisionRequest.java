package com.phuang.model.request;

import lombok.Data;

/**
 * 后台管理员审批决策请求
 */
@Data
public class ApprovalDecisionRequest {

    /** 决策：agree=通过，refuse=拒绝 */
    private String decision;

    /** 审批备注（可选） */
    private String remark;
}
