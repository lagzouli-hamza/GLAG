package com.glag.gmaildashboard.service;

import com.glag.gmaildashboard.dto.EmailAuthDto;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the headers Gmail adds on reception. Only headers written by mx.google.com are trusted:
 * a sender can put its own fake Authentication-Results in the message, but Gmail's is always on top.
 */
final class EmailAuthParser {
    private static final String GMAIL_HOST = "mx.google.com";
    private static final String IP = "([0-9]{1,3}(?:\\.[0-9]{1,3}){3}|[0-9a-fA-F]*:[0-9a-fA-F:.]*[0-9a-fA-F])";
    private static final Pattern CLIENT_IP = Pattern.compile("client-ip=" + IP);
    private static final Pattern SPF_COMMENT_IP = Pattern.compile("(?<![0-9a-fA-F:.])" + IP + " (?:as permitted|is neither)");
    private static final Pattern RECEIVED_IP = Pattern.compile("\\[(?:IPv6:)?" + IP + "]");
    private static final Pattern COMMENT = Pattern.compile("\\([^()]*\\)");
    private static final Pattern VERDICT = Pattern.compile("^(spf|dkim|dmarc)=([a-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MAIL_FROM = Pattern.compile("smtp\\.mailfrom=(\\S+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DKIM_DOMAIN = Pattern.compile("header\\.[id]=(\\S+)", Pattern.CASE_INSENSITIVE);

    private EmailAuthParser() {
    }

    /** Verdicts from Gmail's Authentication-Results header, or null when there is none. */
    static EmailAuthDto parse(List<String> authenticationResults, String fromDomain) {
        String header = gmailResults(authenticationResults);
        if (header == null) {
            return null;
        }

        String spf = "none";
        String spfDomain = "";
        String dkim = "none";
        String dkimDomain = "";
        int dkimRank = -1;
        String dmarc = "none";

        for (String clause : withoutComments(header).split(";")) {
            String part = clause.trim();
            Matcher verdict = VERDICT.matcher(part);
            if (!verdict.find()) {
                continue;
            }
            String result = verdict.group(2).toLowerCase(Locale.ROOT);
            switch (verdict.group(1).toLowerCase(Locale.ROOT)) {
                case "spf" -> {
                    spf = result;
                    spfDomain = domain(part, MAIL_FROM);
                }
                case "dkim" -> {
                    // Several signatures are common: keep a passing one, preferably of the sender's domain.
                    String candidate = domain(part, DKIM_DOMAIN);
                    int rank = ("pass".equals(result) ? 2 : 0) + (sameDomain(candidate, fromDomain) ? 1 : 0);
                    if (rank > dkimRank) {
                        dkimRank = rank;
                        dkim = result;
                        dkimDomain = candidate;
                    }
                }
                default -> dmarc = result;
            }
        }
        return new EmailAuthDto(spf, spfDomain, dkim, dkimDomain, dmarc);
    }

    /** IP of the server that delivered the message to Gmail, or null when Gmail did not record it. */
    static String senderIp(List<String> receivedSpf, List<String> authenticationResults, List<String> received) {
        for (String value : receivedSpf) {
            Matcher matcher = CLIENT_IP.matcher(value);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        String results = gmailResults(authenticationResults);
        if (results != null) {
            Matcher matcher = SPF_COMMENT_IP.matcher(results);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        for (String value : received) {
            String line = unfold(value);
            int by = line.indexOf(" by " + GMAIL_HOST);
            if (by > 0) {
                Matcher matcher = RECEIVED_IP.matcher(line.substring(0, by));
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        }
        return null;
    }

    private static String gmailResults(List<String> headers) {
        return headers.stream()
                .map(EmailAuthParser::unfold)
                .filter(value -> value.toLowerCase(Locale.ROOT).startsWith(GMAIL_HOST + ";"))
                .findFirst()
                .orElse(null);
    }

    private static String unfold(String value) {
        return value.replaceAll("\\s+", " ").trim();
    }

    private static String withoutComments(String value) {
        String previous;
        String current = value;
        do {
            previous = current;
            current = COMMENT.matcher(previous).replaceAll(" ");
        } while (!current.equals(previous));
        return current;
    }

    private static String domain(String clause, Pattern pattern) {
        Matcher matcher = pattern.matcher(clause);
        if (!matcher.find()) {
            return "";
        }
        String value = matcher.group(1).replace("\"", "");
        return value.substring(value.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean sameDomain(String left, String right) {
        if (left.isBlank() || right == null || right.isBlank()) {
            return false;
        }
        return left.equals(right) || left.endsWith("." + right) || right.endsWith("." + left);
    }
}
