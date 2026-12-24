package com.phuang.bussiness.approval.service;

import com.phuang.bussiness.approval.entity.ApprovalRecord;
import com.phuang.bussiness.approval.model.ApprovalRecordStatus;

import java.util.List;
import java.util.Optional;

/**
 * 审批单操作
 */
public interface ApprovalRecordService {

    ApprovalRecord submit(String userId, String title, String approvalForm);

    ApprovalRecord submit(String userId, String title, String approvalForm, String orderId);

    Optional<ApprovalRecord> findByProcessInstanceId(String processInstanceId);

    /** 查询审批单列表，status 为 null 时返回全部，均按提交时间倒序。 */
    List<ApprovalRecord> list(ApprovalRecordStatus status);

    /** 管理员做出审批决策，审批单不存在或非待审批状态时返回 empty。 */
    Optional<ApprovalRecord> decide(String processInstanceId, boolean agree, String remark);

    Optional<ApprovalRecord> findLatestByUserId(String userId);

    boolean cancel(String processInstanceId);

    Optional<ApprovalRecord> findLatestByOrderId(String orderId);
}
