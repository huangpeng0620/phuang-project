package com.phuang.bussiness.approval.model;

import com.baomidou.mybatisplus.annotation.EnumValue;
import lombok.Getter;

/**
 * 差旅审批单状态枚举
 */
@Getter
public enum ApprovalRecordStatus {

    /**
     * 待审批
     */
    PENDING("PENDING", "待审批"),
    /**
     * 已通过
     */
    APPROVED("APPROVED", "已通过"),
    /**
     * 已拒绝
     */
    REJECTED("REJECTED", "已拒绝"),
    /**
     * 已撤销
     */
    CANCELLED("CANCELLED", "已撤销");

    /** 存入数据库的值（与历史字符串兼容） */
    @EnumValue
    private final String code;

    /** 中文显示名 */
    private final String label;

    ApprovalRecordStatus(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 根据 code 安全解析，非法值返回 null */
    public static ApprovalRecordStatus of(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (ApprovalRecordStatus s : values()) {
            if (s.code.equalsIgnoreCase(code)) {
                return s;
            }
        }
        return null;
    }
}
