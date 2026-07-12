package com.glag.gmaildashboard.dto;

import com.glag.gmaildashboard.entity.GmailAccountStatus;

import java.time.Instant;

public record GmailAccountDto(
        Long id,
        String requestedEmail,
        String email,
        String googleUserId,
        boolean active,
        GmailAccountStatus status,
        Instant createdAt,
        Instant updatedAt
) {
}
