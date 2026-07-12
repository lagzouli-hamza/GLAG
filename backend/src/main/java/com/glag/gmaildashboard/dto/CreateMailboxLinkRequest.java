package com.glag.gmaildashboard.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record CreateMailboxLinkRequest(
        @Email @NotBlank String email
) {
}
