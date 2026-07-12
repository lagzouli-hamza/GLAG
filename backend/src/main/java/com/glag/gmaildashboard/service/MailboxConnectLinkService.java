package com.glag.gmaildashboard.service;

import com.glag.gmaildashboard.config.AppProperties;
import com.glag.gmaildashboard.dto.MailboxConnectLinkDto;
import com.glag.gmaildashboard.entity.MailboxConnectLink;
import com.glag.gmaildashboard.repository.MailboxConnectLinkRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

@Service
public class MailboxConnectLinkService {
    private final AppProperties properties;
    private final MailboxConnectLinkRepository repository;
    private final SecureRandom secureRandom = new SecureRandom();

    public MailboxConnectLinkService(AppProperties properties, MailboxConnectLinkRepository repository) {
        this.properties = properties;
        this.repository = repository;
    }

    @Transactional
    public MailboxConnectLinkDto createLink() {
        return createLink(null);
    }

    @Transactional
    public MailboxConnectLinkDto createLink(String email) {
        String token = generateToken();
        MailboxConnectLink link = new MailboxConnectLink();
        link.setToken(token);
        link.setRequestedEmail(email);
        link.setCreatedAt(Instant.now());
        link.setUsed(false);
        repository.save(link);
        return new MailboxConnectLinkDto(token, properties.frontendUrl() + "/newmailbox/" + token);
    }

    @Transactional(readOnly = true)
    public String requestedEmail(String token) {
        return repository.findById(token)
                .map(MailboxConnectLink::getRequestedEmail)
                .orElse(null);
    }

    @Transactional
    public void markUsed(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        repository.findById(token).ifPresent(link -> {
            link.setUsed(true);
            link.setUsedAt(Instant.now());
        });
    }

    private String generateToken() {
        byte[] bytes = new byte[18];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
