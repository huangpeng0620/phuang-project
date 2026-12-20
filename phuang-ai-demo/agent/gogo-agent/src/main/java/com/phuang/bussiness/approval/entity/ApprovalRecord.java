package com.phuang.bussiness.approval.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.phuang.bussiness.approval.model.ApprovalRecordStatus;
import com.phuang.handler.InstantTypeHandler;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 差旅审批记录
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "approval_record", autoResultMap = true)
public class ApprovalRecord {

    @TableId(value = "process_instance_id", type = IdType.INPUT)
    private String processInstanceId;

    private String userId;

    private String title;

    private ApprovalRecordStatus status;

    private String approvalForm;

    private String remark;

    @TableField(typeHandler = InstantTypeHandler.class)
    private Instant submitTime;

    @TableField(typeHandler = InstantTypeHandler.class)
    private Instant updateTime;

    /** 关联的差旅单ID */
    private String orderId;

    public ApprovalRecord(String processInstanceId, String userId, String title, ApprovalRecordStatus status,
                          String approvalForm, String remark, Instant submitTime, Instant updateTime) {
        this.processInstanceId = processInstanceId;
        this.userId = userId;
        this.title = title;
        this.status = status;
        this.approvalForm = approvalForm;
        this.remark = remark;
        this.submitTime = submitTime;
        this.updateTime = updateTime;
    }
}
