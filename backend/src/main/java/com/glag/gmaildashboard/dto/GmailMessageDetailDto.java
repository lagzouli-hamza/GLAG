package com.glag.gmaildashboard.dto;

import java.time.Instant;
import java.util.List;

public record GmailMessageDetailDto(
        String id,
        Long accountId,
        String accountEmail,
        String threadId,
        String label,
        String sender,
        List<String> recipients,
        String subject,
        String snippet,
        Instant receivedAt,
        boolean read,
        String plainTextBody,
        String htmlBody
) {
}
