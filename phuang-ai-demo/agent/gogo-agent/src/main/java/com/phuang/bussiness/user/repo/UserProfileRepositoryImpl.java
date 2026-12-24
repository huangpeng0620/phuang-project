package com.phuang.bussiness.user.repo;

import com.phuang.bussiness.user.entity.UserProfile;
import com.phuang.bussiness.user.mapper.UserProfileMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * 用户档案数据库实现（基于 MyBatis-Plus）
 */
@Repository
public class UserProfileRepositoryImpl implements UserProfileRepository {

    @Autowired
    private UserProfileMapper userProfileMapper;

    @Override
    public Optional<UserProfile> findByUserId(String userId) {
        return Optional.ofNullable(userProfileMapper.selectById(userId));
    }

    @Override
    public UserProfile save(UserProfile profile) {
        if (userProfileMapper.selectById(profile.getUserId()) == null) {
            userProfileMapper.insert(profile);
        } else {
            userProfileMapper.updateById(profile);
        }
        return profile;
    }
}
