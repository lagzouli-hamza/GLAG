package com.glag.gmaildashboard.service;

import com.glag.gmaildashboard.config.AppProperties;
import com.glag.gmaildashboard.dto.GmailMessageDetailDto;
import com.glag.gmaildashboard.dto.GmailMessageDto;
import com.glag.gmaildashboard.entity.GmailAccount;
import com.glag.gmaildashboard.entity.GmailAccountStatus;
import com.glag.gmaildashboard.exception.ApiException;
import com.glag.gmaildashboard.repository.GmailAccountRepository;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.googleapis.auth.oauth2.GoogleCredential;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.json.jackson2.JacksonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class GmailApiService {
    private static final int DEFAULT_MAX_RESULTS = 30;
    private static final Pattern IPV4_PATTERN = Pattern.compile("\\b(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\b");
    private static final Pattern EMAIL_DOMAIN_PATTERN = Pattern.compile("@([^>\\s,;]+)");

    private final AppProperties properties;
    private final GmailAccountRepository accountRepository;
    private final GmailAccountService accountService;
    private final EncryptionService encryptionService;
    private final ImapMailService imapMailService;
    private final GoogleOAuthConfigService configService;

    public GmailApiService(
            AppProperties properties,
            GmailAccountRepository accountRepository,
            GmailAccountService accountService,
            EncryptionService encryptionService,
            ImapMailService imapMailService,
            GoogleOAuthConfigService configService
    ) {
        this.properties = properties;
        this.accountRepository = accountRepository;
        this.accountService = accountService;
        this.encryptionService = encryptionService;
        this.imapMailService = imapMailService;
        this.configService = configService;
    }

    @Transactional
    public List<GmailMessageDto> getMessages(Long accountId, String label, String query) {
        return getMessages(accountId, label, query, DEFAULT_MAX_RESULTS);
    }

    @Transactional
    public List<GmailMessageDto> getMessages(Long accountId, String label, String query, int maxResults) {
        GmailAccount account = accountService.getActiveAccount(accountId);
        int cappedMax = cappedMax(maxResults);
        if (imapMailService.isImapAccount(account)) {
            return imapMailService.getMessages(account, normalizeLabel(label), query, cappedMax);
        }
        return fetchMessages(account, normalizeLabel(label), query, cappedMax);
    }

    @Transactional
    public GmailMessageDetailDto getMessageDetail(Long accountId, String messageId, String label) {
        GmailAccount account = accountService.getActiveAccount(accountId);
        if (imapMailService.isImapAccount(account)) {
            return imapMailService.getMessageDetail(account, messageId, normalizeLabel(label));
        }
        try {
            Message message = gmailClient(account).users().messages()
                    .get("me", messageId)
                    .setFormat("full")
                    .execute();
            return toDetailDto(account, normalizeLabel(label), message);
        } catch (Exception ex) {
            markOAuthError(account);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to read Gmail message: " + ex.getMessage());
        }
    }

    @Transactional
    public List<GmailMessageDto> getAllMessages(String label, Long accountFilter, String query) {
        String normalizedLabel = normalizeLabel(label);
        List<GmailAccount> accounts = accountFilter == null
                ? accountRepository.findByActiveTrueOrderByEmailAsc()
                : List.of(accountService.getActiveAccount(accountFilter));

        return accounts.stream()
                .flatMap(account -> {
                    if (imapMailService.isImapAccount(account)) {
                        return imapMailService.getMessages(account, normalizedLabel, query, DEFAULT_MAX_RESULTS).stream();
                    }
                    return fetchMessages(account, normalizedLabel, query, DEFAULT_MAX_RESULTS).stream();
                })
                .sorted(Comparator.comparing(GmailMessageDto::receivedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private List<GmailMessageDto> fetchMessages(GmailAccount account, String label, String query) {
        return fetchMessages(account, label, query, DEFAULT_MAX_RESULTS);
    }

    private List<GmailMessageDto> fetchMessages(GmailAccount account, String label, String query, int maxResults) {
        try {
            LabelQuery labelQuery = labelQuery(label, query);
            Gmail gmail = gmailClient(account);
            Gmail.Users.Messages.List request = gmail.users().messages()
                    .list("me")
                    .setLabelIds(List.of(labelQuery.gmailLabel()))
                    .setMaxResults((long) cappedMax(maxResults))
                    .setIncludeSpamTrash("SPAM".equals(labelQuery.gmailLabel()));

            if (labelQuery.query() != null && !labelQuery.query().isBlank()) {
                request.setQ(labelQuery.query());
            }

            ListMessagesResponse response = request.execute();
            if (response.getMessages() == null) {
                return List.of();
            }

            List<GmailMessageDto> messages = new ArrayList<>();
            for (Message listedMessage : response.getMessages()) {
                Message fullMessage = gmail.users().messages()
                        .get("me", listedMessage.getId())
                        .setFormat("metadata")
                        .setMetadataHeaders(List.of("From", "Subject", "Date", "Received", "Authentication-Results", "Received-SPF"))
                        .execute();
                messages.add(toDto(account, label, fullMessage));
            }
            account.setStatus(GmailAccountStatus.ACTIVE);
            return messages;
        } catch (Exception ex) {
            markOAuthError(account);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to read Gmail messages for " + account.getEmail() + ": " + ex.getMessage());
        }
    }

    private Gmail gmailClient(GmailAccount account) throws Exception {
        String refreshToken = encryptionService.decrypt(account.getEncryptedRefreshToken());
        Credential credential = new GoogleCredential.Builder()
                .setTransport(GoogleNetHttpTransport.newTrustedTransport())
                .setJsonFactory(JacksonFactory.getDefaultInstance())
                .setClientSecrets(configService.clientId(), configService.clientSecret())
                .build()
                .setRefreshToken(refreshToken);

        credential.refreshToken();
        if (credential.getAccessToken() == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Unable to refresh Google access token");
        }

        return new Gmail.Builder(
                GoogleNetHttpTransport.newTrustedTransport(),
                JacksonFactory.getDefaultInstance(),
                credential
        ).setApplicationName("GLAG Gmail Dashboard").build();
    }

    private GmailMessageDto toDto(GmailAccount account, String label, Message message) {
        return new GmailMessageDto(
                message.getId(),
                account.getId(),
                account.getEmail(),
                message.getThreadId(),
                label,
                header(message, "From"),
                senderDomain(header(message, "From")),
                sourceIps(message),
                defaultString(header(message, "Subject"), "(No subject)"),
                message.getSnippet(),
                receivedAt(message),
                isRead(message)
        );
    }

    private GmailMessageDetailDto toDetailDto(GmailAccount account, String label, Message message) {
        MessagePart payload = message.getPayload();
        return new GmailMessageDetailDto(
                message.getId(),
                account.getId(),
                account.getEmail(),
                message.getThreadId(),
                label,
                header(message, "From"),
                splitRecipients(header(message, "To")),
                defaultString(header(message, "Subject"), "(No subject)"),
                message.getSnippet(),
                receivedAt(message),
                isRead(message),
                findBody(payload, "text/plain").orElse(""),
                findBody(payload, "text/html").orElse("")
        );
    }

    private Optional<String> findBody(MessagePart part, String mimeType) {
        if (part == null) {
            return Optional.empty();
        }
        if (mimeType.equalsIgnoreCase(part.getMimeType()) && part.getBody() != null && part.getBody().getData() != null) {
            return Optional.of(decodeBody(part.getBody().getData()));
        }
        if (part.getParts() == null) {
            return Optional.empty();
        }
        for (MessagePart child : part.getParts()) {
            Optional<String> result = findBody(child, mimeType);
            if (result.isPresent()) {
                return result;
            }
        }
        return Optional.empty();
    }

    private String decodeBody(String data) {
        byte[] bytes = Base64.getUrlDecoder().decode(data);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private String header(Message message, String name) {
        if (message.getPayload() == null || message.getPayload().getHeaders() == null) {
            return "";
        }
        return message.getPayload().getHeaders().stream()
                .filter(header -> name.equalsIgnoreCase(header.getName()))
                .findFirst()
                .map(MessagePartHeader::getValue)
                .orElse("");
    }

    private List<String> headers(Message message, List<String> names) {
        if (message.getPayload() == null || message.getPayload().getHeaders() == null) {
            return List.of();
        }
        Set<String> wanted = new LinkedHashSet<>(names.stream().map(value -> value.toLowerCase(Locale.ROOT)).toList());
        return message.getPayload().getHeaders().stream()
                .filter(header -> wanted.contains(header.getName().toLowerCase(Locale.ROOT)))
                .map(MessagePartHeader::getValue)
                .filter(value -> value != null && !value.isBlank())
                .toList();
    }

    private List<String> sourceIps(Message message) {
        Set<String> ips = new LinkedHashSet<>();
        for (String value : headers(message, List.of("Received", "Authentication-Results", "Received-SPF"))) {
            Matcher matcher = IPV4_PATTERN.matcher(value);
            while (matcher.find()) {
                ips.add(matcher.group());
            }
        }
        return new ArrayList<>(ips);
    }

    private String senderDomain(String sender) {
        if (sender == null || sender.isBlank()) {
            return "";
        }
        Matcher matcher = EMAIL_DOMAIN_PATTERN.matcher(sender);
        return matcher.find() ? matcher.group(1).toLowerCase(Locale.ROOT) : "";
    }

    private Instant receivedAt(Message message) {
        if (message.getInternalDate() == null) {
            return null;
        }
        return Instant.ofEpochMilli(message.getInternalDate());
    }

    private boolean isRead(Message message) {
        return message.getLabelIds() == null || !message.getLabelIds().contains("UNREAD");
    }

    private List<String> splitRecipients(String recipients) {
        if (recipients == null || recipients.isBlank()) {
            return List.of();
        }
        return List.of(recipients.split(",\\s*"));
    }

    private String normalizeLabel(String label) {
        String normalized = label == null ? "INBOX" : label.trim().toUpperCase(Locale.ROOT);
        if (!List.of("INBOX", "SPAM", "PRIMARY", "FORUMS", "PROMOTIONS", "UPDATES", "SOCIAL").contains(normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Unsupported Gmail label");
        }
        return normalized;
    }

    private LabelQuery labelQuery(String label, String query) {
        String extraQuery = switch (label) {
            case "PRIMARY" -> "category:primary";
            case "FORUMS" -> "";
            case "PROMOTIONS" -> "";
            case "UPDATES" -> "";
            case "SOCIAL" -> "";
            default -> "";
        };
        String gmailLabel = switch (label) {
            case "PRIMARY" -> "INBOX";
            case "FORUMS" -> "CATEGORY_FORUMS";
            case "PROMOTIONS" -> "CATEGORY_PROMOTIONS";
            case "UPDATES" -> "CATEGORY_UPDATES";
            case "SOCIAL" -> "CATEGORY_SOCIAL";
            default -> label;
        };
        String combinedQuery = List.of(defaultString(query, ""), extraQuery).stream()
                .filter(value -> value != null && !value.isBlank())
                .reduce((left, right) -> left + " " + right)
                .orElse("");
        return new LabelQuery(gmailLabel, combinedQuery);
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private int cappedMax(int maxResults) {
        return Math.max(1, Math.min(maxResults, 50));
    }

    private void markOAuthError(GmailAccount account) {
        account.setStatus(GmailAccountStatus.OAUTH_ERROR);
    }

    private record LabelQuery(String gmailLabel, String query) {
    }
}
