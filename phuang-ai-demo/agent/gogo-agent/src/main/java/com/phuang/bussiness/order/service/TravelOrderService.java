package com.phuang.bussiness.order.service;

import com.phuang.bussiness.approval.entity.ApprovalRecord;
import com.phuang.bussiness.order.entity.TravelOrder;

import java.util.Optional;

/**
 * 差旅单与审批单的事务操作
 */
public interface TravelOrderService {

    /** 取消结果，orderCancelled 为 false 表示未撤销审批单。 */
    record CancelOutcome(boolean orderCancelled, boolean approvalCancelled, String cancelledApprovalId) {
    }

    /** 修改结果，包含旧审批撤销情况和新审批单。 */
    record ModifyOutcome(String oldApprovalId, boolean oldApprovalCancelled, ApprovalRecord newApproval) {
    }

    /** 创建差旅单并提交审批。 */
    ApprovalRecord createAndSubmit(TravelOrder order);

    /** 取消差旅单并同步撤销关联审批。 */
    CancelOutcome cancelWithApproval(TravelOrder order);

    /** 修改差旅单并撤销旧审批、提交新审批。 */
    ModifyOutcome modifyAndResubmit(TravelOrder order);

    /** 审批决策并同步差旅单状态。 */
    Optional<ApprovalRecord> decideAndSyncOrder(String processInstanceId, boolean agree, String remark);
}
