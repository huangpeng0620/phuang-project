package com.phuang.bussiness.user.repo;


import com.phuang.bussiness.user.entity.UserProfile;

import java.util.Optional;

public interface UserProfileRepository {

    Optional<UserProfile> findByUserId(String userId);

    UserProfile save(UserProfile profile);
}
