package com.phuang.bussiness.policy.service;

import com.phuang.bussiness.policy.entity.PolicyCheckResult;
import com.phuang.bussiness.policy.entity.TravelPolicy;

/** 差旅政策查询与合规校验。 */
public interface TravelPolicyService {

    /** 根据用户职级和目的城市等级获取差旅政策。 */
    TravelPolicy getPolicy(String userId, String destinationCity);

    /** 校验订单摘要是否符合差旅政策。 */
    PolicyCheckResult checkCompliance(String orderSummaryJson, TravelPolicy policy);
}
