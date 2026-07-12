package com.glag.gmaildashboard.repository;

import com.glag.gmaildashboard.entity.GmailAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GmailAccountRepository extends JpaRepository<GmailAccount, Long> {
    Optional<GmailAccount> findByEmail(String email);

    List<GmailAccount> findByActiveTrueOrderByEmailAsc();
}
