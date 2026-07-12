package com.glag.gmaildashboard.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record ImapConnectRequest(
        @Email @NotBlank String email,
        @NotBlank String appPassword
) {
}
