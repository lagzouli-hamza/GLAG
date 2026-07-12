package com.glag.gmaildashboard.dto;

public record GoogleSettingsDto(
        boolean configured,
        String clientId,
        String redirectUri
) {
}
