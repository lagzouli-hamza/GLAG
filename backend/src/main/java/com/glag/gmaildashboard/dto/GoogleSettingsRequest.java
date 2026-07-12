package com.glag.gmaildashboard.dto;

import jakarta.validation.constraints.NotBlank;

public record GoogleSettingsRequest(
        @NotBlank String clientId,
        @NotBlank String clientSecret,
        String redirectUri
) {
}
