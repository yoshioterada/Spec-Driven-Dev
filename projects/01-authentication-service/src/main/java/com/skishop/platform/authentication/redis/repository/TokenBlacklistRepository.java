package com.skishop.platform.authentication.redis.repository;

import com.skishop.platform.authentication.redis.model.TokenBlacklistEntry;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TokenBlacklistRepository extends CrudRepository<TokenBlacklistEntry, String> {
}
