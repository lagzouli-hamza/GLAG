package com.glag.gmaildashboard.dto;

public record GenerateLinkResponse(
        String state,
        String requestedEmail,
        String url
) {
}
