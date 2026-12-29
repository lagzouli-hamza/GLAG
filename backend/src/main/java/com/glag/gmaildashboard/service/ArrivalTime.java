package com.glag.gmaildashboard.service;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * When a message really reached Gmail. The Date header is written by the sender and can say anything,
 * while the first Received header is added by Google on arrival.
 */
final class ArrivalTime {
    private ArrivalTime() {
    }

    static Instant of(List<String> received, Instant fallback) {
        if (received.isEmpty()) {
            return fallback;
        }
        String latest = received.get(0);
        String date = latest.substring(latest.lastIndexOf(';') + 1)
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("\\s+", " ")
                .trim();
        try {
            return ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException ex) {
            return fallback;
        }
    }
}
