package com.phuang.bussiness.approval.service.impl;

import com.phuang.bussiness.approval.entity.ApprovalRecord;
import com.phuang.bussiness.approval.model.ApprovalRecordStatus;
import com.phuang.bussiness.approval.repo.ApprovalRepository;
import com.phuang.bussiness.approval.service.ApprovalRecordService;
import com.phuang.untils.IdGeneratorUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;


@Slf4j
@Service("approvalRecordService")
public class ApprovalRecordServiceImpl implements ApprovalRecordService {

    @Resource
    private ApprovalRepository approvalRepository;

    @Override
    public ApprovalRecord submit(String userId, String title, String approvalForm) {
        return submit(userId, title, approvalForm, null);
    }

    @Override
    public ApprovalRecord submit(String userId, String title, String approvalForm, String orderId) {
        String processInstanceId = IdGeneratorUtil.next("pi_");
        Instant now = Instant.now();
        ApprovalRecord record = new ApprovalRecord(
                processInstanceId,
                userId,
                title,
                ApprovalRecordStatus.PENDING,
                approvalForm,
                null,
                now,
                now);
        record.setOrderId(orderId);
        approvalRepository.save(record);
        log.info("[ApprovalService] 提交审批 userId={}, processInstanceId={}, orderId={}", userId, processInstanceId, orderId);
        return record;
    }

    @Override
    public Optional<ApprovalRecord> findByProcessInstanceId(String processInstanceId) {
        return approvalRepository.findByProcessInstanceId(processInstanceId);
    }

    /** 查询审批单列表，status 为 null 时返回全部，均按提交时间倒序 */
    @Override
    public List<ApprovalRecord> list(ApprovalRecordStatus status) {
        return status == null ? approvalRepository.findAll() : approvalRepository.findByStatus(status);
    }

    /**
     * 管理员对审批单做出决策
     *
     * @param processInstanceId 审批单ID
     * @param agree             true=通过，false=拒绝
     * @param remark            审批备注（可空）
     * @return 更新后的审批单；审批单不存在或非待审批状态时返回 empty
     */
    @Override
    public Optional<ApprovalRecord> decide(String processInstanceId, boolean agree, String remark) {
        Optional<ApprovalRecord> opt = approvalRepository.findByProcessInstanceId(processInstanceId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        ApprovalRecord record = opt.get();
        if (ApprovalRecordStatus.PENDING != record.getStatus()) {
            log.info("[ApprovalService] 审批单非待审批状态，忽略决策 processInstanceId={}, status={}", processInstanceId, record.getStatus());
            return Optional.empty();
        }
        record.setStatus(agree ? ApprovalRecordStatus.APPROVED : ApprovalRecordStatus.REJECTED);
        if (remark != null && !remark.isBlank()) {
            record.setRemark(remark);
        }
        record.setUpdateTime(Instant.now());
        approvalRepository.save(record);
        log.info("[ApprovalService] 管理员审批 processInstanceId={}, status={}", processInstanceId, record.getStatus());
        return Optional.of(record);
    }

    @Override
    public Optional<ApprovalRecord> findLatestByUserId(String userId) {
        List<ApprovalRecord> records = approvalRepository.findByUserId(userId);
        if (records.isEmpty()) {
            return Optional.empty();
        }
        return records.stream()
                .max(Comparator.comparing(ApprovalRecord::getSubmitTime));
    }

    @Override
    public boolean cancel(String processInstanceId) {
        Optional<ApprovalRecord> opt = approvalRepository.findByProcessInstanceId(processInstanceId);
        if (opt.isEmpty()) {
            return false;
        }
        ApprovalRecord record = opt.get();
        if (ApprovalRecordStatus.CANCELLED == record.getStatus()) {
            return true;
        }
        record.setStatus(ApprovalRecordStatus.CANCELLED);
        record.setUpdateTime(Instant.now());
        approvalRepository.save(record);
        log.info("[ApprovalService] 取消审批 processInstanceId={}", processInstanceId);
        return true;
    }

    @Override
    public Optional<ApprovalRecord> findLatestByOrderId(String orderId) {
        return approvalRepository.findLatestByOrderId(orderId);
    }
}