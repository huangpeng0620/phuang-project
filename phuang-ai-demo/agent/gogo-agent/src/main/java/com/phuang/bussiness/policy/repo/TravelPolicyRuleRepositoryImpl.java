package com.phuang.bussiness.policy.repo;

import com.phuang.bussiness.policy.entity.TravelPolicyRule;
import com.phuang.bussiness.policy.mapper.TravelPolicyRuleMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * 差旅政策规则数据库实现（基于 MyBatis-Plus）
 */
@Repository
public class TravelPolicyRuleRepositoryImpl implements TravelPolicyRuleRepository {

    @Autowired
    private TravelPolicyRuleMapper travelPolicyRuleMapper;

    @Override
    public Optional<TravelPolicyRule> findByLevelAndCityTier(int levelNum, String cityTier) {
        return Optional.ofNullable(
                travelPolicyRuleMapper.findByLevelAndTier(levelNum, cityTier));
    }
}
