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
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.json.jackson2.JacksonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.History;
import com.google.api.services.gmail.model.HistoryMessageAdded;
import com.google.api.services.gmail.model.ListHistoryResponse;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class GmailApiService {
    private static final Logger log = LoggerFactory.getLogger(GmailApiService.class);
    private static final int DEFAULT_MAX_RESULTS = 30;
    private static final int MAX_CACHED_MESSAGES = 5000;
    private static final int PARALLEL_DOWNLOADS = 6;
    private static final int MAX_HISTORY_PAGES = 4;
    private static final Comparator<GmailMessageDto> BY_ARRIVAL =
            Comparator.comparing(GmailMessageDto::receivedAt, Comparator.nullsLast(Comparator.reverseOrder()));
    private static final List<String> HEADERS =
            List.of("From", "Subject", "Date", "Received", "Authentication-Results", "Received-SPF");
    private static final Map<String, String> CATEGORIES = Map.of(
            "CATEGORY_PERSONAL", "PRIMARY",
            "CATEGORY_PROMOTIONS", "PROMOTIONS",
            "CATEGORY_UPDATES", "UPDATES",
            "CATEGORY_SOCIAL", "SOCIAL",
            "CATEGORY_FORUMS", "FORUMS"
    );
    private static final Pattern EMAIL_DOMAIN_PATTERN = Pattern.compile("@([^>\\s,;]+)");

    private final AppProperties properties;
    private final GmailAccountRepository accountRepository;
    private final GmailAccountService accountService;
    private final EncryptionService encryptionService;
    private final ImapMailService imapMailService;
    private final GoogleOAuthConfigService configService;

    private final ExecutorService downloadPool = Executors.newFixedThreadPool(16, task -> {
        Thread thread = new Thread(task, "gmail-download");
        thread.setDaemon(true);
        return thread;
    });
    /** Keeps the access token between polls instead of asking Google for a new one each time. */
    private final Map<Long, CachedClient> clients = new ConcurrentHashMap<>();
    /** Where to read history from when every listed message is too old for it. */
    private final Map<Long, BigInteger> firstHistoryIds = new ConcurrentHashMap<>();
    /** Headers never change once a message is received, so each message is downloaded only once. */
    private final Map<String, Message> messageCache = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Message> eldest) {
                    return size() > MAX_CACHED_MESSAGES;
                }
            });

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

    /**
     * Latest messages of Inbox and Spam together, newest first. Not transactional on purpose:
     * a poll must not hold a database connection while it waits for Google.
     */
    public List<GmailMessageDto> getRecentMessages(Long accountId, int maxResults, boolean reconnect) {
        if (reconnect) {
            clients.remove(accountId); // Ask Google for a new access token.
        }
        GmailAccount account = accountService.getActiveAccount(accountId);
        int max = cappedMax(maxResults);
        try {
            List<GmailMessageDto> messages = new ArrayList<>();
            if (imapMailService.isImapAccount(account)) {
                messages.addAll(imapMailService.getMessages(account, "INBOX", null, max));
                messages.addAll(imapMailService.getMessages(account, "SPAM", null, max));
            } else {
                Gmail gmail = cachedClient(account);
                List<GmailMessageDto> listed = new ArrayList<>();
                listed.addAll(recentMessages(gmail, account, "INBOX", max));
                listed.addAll(recentMessages(gmail, account, "SPAM", max));
                messages.addAll(listed);
                messages.addAll(arrivedOutOfOrder(gmail, account, listed, max));
            }
            saveStatus(account, GmailAccountStatus.ACTIVE);
            return messages.stream()
                    .sorted(Comparator.comparing(GmailMessageDto::receivedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(max)
                    .toList();
        } catch (Exception ex) {
            clients.remove(accountId);
            if (String.valueOf(ex.getMessage()).contains("invalid_grant")) {
                saveStatus(account, GmailAccountStatus.OAUTH_ERROR);
                throw new ApiException(HttpStatus.CONFLICT, "Connexion Google expirée. Reconnectez cette boîte.");
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to read Gmail messages for " + account.getEmail() + ": " + ex.getMessage());
        }
    }

    private List<GmailMessageDto> recentMessages(Gmail gmail, GmailAccount account, String label, int max) throws Exception {
        ListMessagesResponse response = gmail.users().messages()
                .list("me")
                .setLabelIds(List.of(label))
                .setMaxResults((long) max)
                .setIncludeSpamTrash("SPAM".equals(label))
                .execute();
        if (response.getMessages() == null) {
            return List.of();
        }

        return loadMessages(gmail, account, response.getMessages(), true).stream()
                .map(message -> toDto(account, "SPAM".equals(label) ? "SPAM" : inboxCategory(message), message))
                .toList();
    }

    /** Downloads messages a few at a time: 50 one after the other would take several seconds. */
    private List<Message> loadMessages(Gmail gmail, GmailAccount account, List<Message> listed, boolean useCache) throws Exception {
        Map<String, Message> loaded = new ConcurrentHashMap<>();
        List<Callable<Void>> downloads = new ArrayList<>();
        for (Message item : listed) {
            String key = account.getId() + ":" + item.getId();
            Message cached = useCache ? messageCache.get(key) : null;
            if (cached != null) {
                loaded.put(item.getId(), cached);
                continue;
            }
            downloads.add(() -> {
                try {
                    Message message = gmail.users().messages()
                            .get("me", item.getId())
                            .setFormat("metadata")
                            .setMetadataHeaders(HEADERS)
                            .execute();
                    if (messageCache.put(key, message) == null) {
                        logDateGap(account, message);
                    }
                    loaded.put(item.getId(), message);
                } catch (GoogleJsonResponseException ex) {
                    if (ex.getStatusCode() != 404) { // 404: deleted since the list was read.
                        throw ex;
                    }
                }
                return null;
            });
        }
        for (int start = 0; start < downloads.size(); start += PARALLEL_DOWNLOADS) {
            int end = Math.min(start + PARALLEL_DOWNLOADS, downloads.size());
            for (Future<Void> download : downloadPool.invokeAll(downloads.subList(start, end))) {
                try {
                    download.get();
                } catch (ExecutionException ex) {
                    throw ex.getCause() instanceof Exception cause ? cause : ex;
                }
            }
        }
        return listed.stream()
                .map(item -> loaded.get(item.getId()))
                .filter(message -> message != null)
                .toList();
    }

    /**
     * Gmail lists messages by their own date, so one that carries an old date is missing from the top of the
     * list although it just arrived. Gmail's history is in order of arrival: take from it what the list lacks.
     */
    private List<GmailMessageDto> arrivedOutOfOrder(Gmail gmail, GmailAccount account, List<GmailMessageDto> listed, int max) throws Exception {
        Set<String> known = new HashSet<>();
        listed.forEach(message -> known.add(message.id()));
        // Go back as far as the oldest message that will be shown.
        List<BigInteger> starts = new ArrayList<>(listed.stream()
                .sorted(BY_ARRIVAL)
                .limit(max)
                .map(message -> messageCache.get(account.getId() + ":" + message.id()))
                .filter(message -> message != null && message.getHistoryId() != null)
                .map(Message::getHistoryId)
                .sorted()
                .toList());
        BigInteger firstSeen = firstHistoryIds.get(account.getId());
        if (firstSeen == null) {
            firstSeen = gmail.users().getProfile("me").execute().getHistoryId();
            firstHistoryIds.put(account.getId(), firstSeen);
        }
        starts.add(firstSeen);

        for (BigInteger start : starts) {
            try {
                List<Message> missing = addedSince(gmail, start).stream()
                        .filter(message -> !known.contains(message.getId()))
                        .toList();
                // Ids grow with time: keep the newest. Not cached, because these can still be moved or deleted.
                missing = missing.stream()
                        .sorted(Comparator.comparing(Message::getId, Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder())).reversed())
                        .limit(max)
                        .toList();
                List<GmailMessageDto> found = new ArrayList<>();
                for (Message message : loadMessages(gmail, account, missing, false)) {
                    List<String> labels = message.getLabelIds() == null ? List.of() : message.getLabelIds();
                    if (labels.contains("SPAM")) {
                        found.add(toDto(account, "SPAM", message));
                    } else if (labels.contains("INBOX")) {
                        found.add(toDto(account, inboxCategory(message), message));
                    }
                }
                return found;
            } catch (GoogleJsonResponseException ex) {
                if (ex.getStatusCode() != 404) { // 404: Gmail no longer keeps history that old.
                    throw ex;
                }
            }
        }
        firstHistoryIds.remove(account.getId());
        return List.of();
    }

    private List<Message> addedSince(Gmail gmail, BigInteger start) throws Exception {
        Map<String, Message> added = new LinkedHashMap<>();
        String page = null;
        for (int i = 0; i < MAX_HISTORY_PAGES; i++) {
            ListHistoryResponse response = gmail.users().history()
                    .list("me")
                    .setStartHistoryId(start)
                    .setHistoryTypes(List.of("messageAdded"))
                    .setMaxResults(500L)
                    .setPageToken(page)
                    .execute();
            if (response.getHistory() != null) {
                for (History history : response.getHistory()) {
                    if (history.getMessagesAdded() == null) {
                        continue;
                    }
                    for (HistoryMessageAdded item : history.getMessagesAdded()) {
                        List<String> labels = item.getMessage().getLabelIds();
                        if (labels != null && (labels.contains("INBOX") || labels.contains("SPAM"))) {
                            added.put(item.getMessage().getId(), item.getMessage());
                        }
                    }
                }
            }
            page = response.getNextPageToken();
            if (page == null) {
                break;
            }
        }
        return List.copyOf(added.values());
    }

    private String inboxCategory(Message message) {
        if (message.getLabelIds() == null) {
            return "INBOX";
        }
        return message.getLabelIds().stream()
                .map(CATEGORIES::get)
                .filter(category -> category != null)
                .findFirst()
                .orElse("INBOX");
    }

    private Gmail cachedClient(GmailAccount account) throws Exception {
        CachedClient cached = clients.get(account.getId());
        if (cached == null || !cached.encryptedToken().equals(account.getEncryptedRefreshToken())) {
            cached = new CachedClient(account.getEncryptedRefreshToken(), gmailClient(account));
            clients.put(account.getId(), cached);
        }
        return cached.gmail();
    }

    private void saveStatus(GmailAccount account, GmailAccountStatus status) {
        if (account.getStatus() == status) {
            return;
        }
        accountRepository.findById(account.getId()).ifPresent(current -> {
            current.setStatus(status);
            accountRepository.save(current);
        });
    }

    private List<GmailMessageDto> fetchMessages(GmailAccount account, String label, String query) {
        return fetchMessages(account, label, query, DEFAULT_MAX_RESULTS);
    }

    private List<GmailMessageDto> fetchMessages(GmailAccount account, String label, String query, int maxResults) {
        try {
            LabelQuery labelQuery = labelQuery(label, query);
            Gmail gmail = cachedClient(account);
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

            List<GmailMessageDto> messages = new ArrayList<>(loadMessages(gmail, account, response.getMessages(), false).stream()
                    .map(message -> toDto(account, label, message))
                    .toList());
            boolean spam = "SPAM".equals(label);
            if ((spam || "INBOX".equals(label)) && (query == null || query.isBlank())) {
                arrivedOutOfOrder(gmail, account, messages, cappedMax(maxResults)).stream()
                        .filter(message -> spam == "SPAM".equals(message.label()))
                        .forEach(messages::add);
                messages = messages.stream().sorted(BY_ARRIVAL).limit(cappedMax(maxResults)).toList();
            }
            account.setStatus(GmailAccountStatus.ACTIVE);
            return messages;
        } catch (Exception ex) {
            clients.remove(account.getId());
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
        List<String> authResults = headers(message, "Authentication-Results");
        String domain = senderDomain(header(message, "From"));
        String ip = EmailAuthParser.senderIp(headers(message, "Received-SPF"), authResults, headers(message, "Received"));
        return new GmailMessageDto(
                message.getId(),
                account.getId(),
                account.getEmail(),
                message.getThreadId(),
                label,
                header(message, "From"),
                domain,
                ip == null ? List.of() : List.of(ip),
                defaultString(header(message, "Subject"), "(No subject)"),
                snippet(message),
                receivedAt(message),
                isRead(message),
                EmailAuthParser.parse(authResults, domain)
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
                snippet(message),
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

    private List<String> headers(Message message, String name) {
        if (message.getPayload() == null || message.getPayload().getHeaders() == null) {
            return List.of();
        }
        return message.getPayload().getHeaders().stream()
                .filter(header -> name.equalsIgnoreCase(header.getName()))
                .map(MessagePartHeader::getValue)
                .filter(value -> value != null && !value.isBlank())
                .toList();
    }

    private String senderDomain(String sender) {
        if (sender == null || sender.isBlank()) {
            return "";
        }
        Matcher matcher = EMAIL_DOMAIN_PATTERN.matcher(sender);
        return matcher.find() ? matcher.group(1).toLowerCase(Locale.ROOT) : "";
    }

    /** Shows in the logs whether Gmail's own date can be trusted. No address or content is written. */
    private void logDateGap(GmailAccount account, Message message) {
        Instant arrived = receivedAt(message);
        if (arrived == null || message.getInternalDate() == null) {
            return;
        }
        long hours = Duration.between(Instant.ofEpochMilli(message.getInternalDate()), arrived).toHours();
        if (hours != 0) {
            log.info("Account {}: a message arrived {} h away from the date Gmail gives it", account.getId(), hours);
        }
    }

    private Instant receivedAt(Message message) {
        Instant gmailDate = message.getInternalDate() == null ? null : Instant.ofEpochMilli(message.getInternalDate());
        return ArrivalTime.of(headers(message, "Received"), gmailDate);
    }

    /** Gmail sends the preview with HTML entities such as &#39;. */
    private String snippet(Message message) {
        return message.getSnippet() == null ? "" : HtmlUtils.htmlUnescape(message.getSnippet());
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

    private record CachedClient(String encryptedToken, Gmail gmail) {
    }

    private record LabelQuery(String gmailLabel, String query) {
    }
}
