package com.glag.gmaildashboard.repository;

import com.glag.gmaildashboard.entity.GmailMessageCache;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GmailMessageCacheRepository extends JpaRepository<GmailMessageCache, Long> {
    void deleteByAccountId(Long accountId);
}
