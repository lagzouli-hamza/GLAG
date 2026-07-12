package com.glag.gmaildashboard.service;

import com.glag.gmaildashboard.dto.GmailAccountDto;
import com.glag.gmaildashboard.entity.GmailAccount;
import com.glag.gmaildashboard.exception.ApiException;
import com.glag.gmaildashboard.repository.GmailAccountRepository;
import com.glag.gmaildashboard.repository.GmailMessageCacheRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class GmailAccountService {
    private final GmailAccountRepository accountRepository;
    private final GmailMessageCacheRepository messageCacheRepository;

    public GmailAccountService(GmailAccountRepository accountRepository, GmailMessageCacheRepository messageCacheRepository) {
        this.accountRepository = accountRepository;
        this.messageCacheRepository = messageCacheRepository;
    }

    @Transactional(readOnly = true)
    public List<GmailAccountDto> getAccounts() {
        return accountRepository.findAll().stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public GmailAccount getActiveAccount(Long id) {
        GmailAccount account = accountRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Gmail account not found"));
        if (!account.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Gmail account is disabled");
        }
        return account;
    }

    @Transactional
    public void deleteAccount(Long id) {
        GmailAccount account = accountRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Gmail account not found"));
        messageCacheRepository.deleteByAccountId(account.getId());
        accountRepository.delete(account);
    }

    public GmailAccountDto toDto(GmailAccount account) {
        return new GmailAccountDto(
                account.getId(),
                account.getRequestedEmail(),
                account.getEmail(),
                account.getGoogleUserId(),
                account.isActive(),
                account.getStatus(),
                account.getCreatedAt(),
                account.getUpdatedAt()
        );
    }
}
