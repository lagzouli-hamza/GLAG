package com.glag.gmaildashboard.dto;

public record GoogleConfigStatusDto(
        boolean configured,
        String message
) {
}
