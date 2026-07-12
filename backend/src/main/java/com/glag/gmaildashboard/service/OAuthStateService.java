package com.glag.gmaildashboard.service;

import com.glag.gmaildashboard.entity.OAuthState;
import com.glag.gmaildashboard.exception.ApiException;
import com.glag.gmaildashboard.repository.OAuthStateRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

@Service
public class OAuthStateService {
    private final OAuthStateRepository repository;
    private final SecureRandom secureRandom = new SecureRandom();

    public OAuthStateService(OAuthStateRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public OAuthState create(String requestedEmail) {
        OAuthState state = new OAuthState();
        state.setState(generateState());
        state.setRequestedEmail(requestedEmail);
        state.setCreatedAt(Instant.now());
        state.setUsed(false);
        return repository.save(state);
    }

    @Transactional(readOnly = true)
    public OAuthState requireUnused(String value) {
        if (value == null || value.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OAuth state is required");
        }
        OAuthState state = repository.findByState(value)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "OAuth state is invalid"));
        if (state.isUsed()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OAuth state was already used");
        }
        return state;
    }

    @Transactional
    public void markUsed(String value) {
        OAuthState state = requireUnused(value);
        state.setUsed(true);
        state.setUsedAt(Instant.now());
    }

    private String generateState() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
