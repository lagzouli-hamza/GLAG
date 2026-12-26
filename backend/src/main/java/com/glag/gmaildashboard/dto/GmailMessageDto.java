package com.glag.gmaildashboard.dto;

import java.time.Instant;
import java.util.List;

public record GmailMessageDto(
        String id,
        Long accountId,
        String accountEmail,
        String threadId,
        String label,
        String sender,
        String senderDomain,
        List<String> sourceIps,
        String subject,
        String snippet,
        Instant receivedAt,
        boolean read,
        EmailAuthDto auth
) {
}
