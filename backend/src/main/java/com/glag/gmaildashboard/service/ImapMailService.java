package com.glag.gmaildashboard.service;

import com.glag.gmaildashboard.dto.GmailMessageDetailDto;
import com.glag.gmaildashboard.dto.GmailMessageDto;
import com.glag.gmaildashboard.entity.GmailAccount;
import com.glag.gmaildashboard.entity.GmailAccountStatus;
import com.glag.gmaildashboard.exception.ApiException;
import com.glag.gmaildashboard.repository.GmailAccountRepository;
import jakarta.mail.BodyPart;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeUtility;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ImapMailService {
    public static final String IMAP_ACCOUNT_MARKER = "imap";
    private static final Pattern EMAIL_DOMAIN_PATTERN = Pattern.compile("@([^>\\s,;]+)");

    private final GmailAccountRepository accountRepository;
    private final EncryptionService encryptionService;

    public ImapMailService(GmailAccountRepository accountRepository, EncryptionService encryptionService) {
        this.accountRepository = accountRepository;
        this.encryptionService = encryptionService;
    }

    @Transactional
    public GmailAccount connect(String email, String appPassword) {
        try {
            Store store = openStore(email, appPassword);
            store.close();

            GmailAccount account = accountRepository.findByEmail(email).orElseGet(GmailAccount::new);
            account.setEmail(email);
            account.setGoogleUserId(IMAP_ACCOUNT_MARKER);
            account.setEncryptedRefreshToken(encryptionService.encrypt(appPassword));
            account.setActive(true);
            account.setStatus(GmailAccountStatus.ACTIVE);
            return accountRepository.save(account);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAP connection failed. Check Gmail app password and IMAP activation.");
        }
    }

    public List<GmailMessageDto> getMessages(GmailAccount account, String label, String query) {
        return getMessages(account, label, query, 25);
    }

    public List<GmailMessageDto> getMessages(GmailAccount account, String label, String query, int maxResults) {
        try {
            Store store = openStore(account);
            Folder folder = openFolder(store, label);
            Message[] rawMessages = folder.getMessages();
            List<GmailMessageDto> messages = new ArrayList<>();
            int cappedMax = Math.max(1, Math.min(maxResults, 50));

            int start = Math.max(0, rawMessages.length - Math.max(50, cappedMax * 2));
            for (int i = rawMessages.length - 1; i >= start; i--) {
                Message message = rawMessages[i];
                GmailMessageDto dto = toDto(account, label, message);
                if (matches(dto, query)) {
                    messages.add(dto);
                }
                if (messages.size() >= cappedMax) {
                    break;
                }
            }

            folder.close(false);
            store.close();
            return messages.stream()
                    .sorted(Comparator.comparing(GmailMessageDto::receivedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to read IMAP messages for " + account.getEmail() + ": " + ex.getMessage());
        }
    }

    public GmailMessageDetailDto getMessageDetail(GmailAccount account, String messageId, String label) {
        try {
            Store store = openStore(account);
            Folder folder = openFolder(store, label);
            Message message = folder.getMessage(Integer.parseInt(messageId));
            GmailMessageDetailDto dto = new GmailMessageDetailDto(
                    messageId,
                    account.getId(),
                    account.getEmail(),
                    "",
                    label,
                    addresses(message.getFrom()),
                    List.of(addresses(message.getRecipients(Message.RecipientType.TO))),
                    subject(message),
                    "",
                    receivedAt(message),
                    !message.isSet(Flags.Flag.SEEN),
                    extractText(message),
                    ""
            );
            folder.close(false);
            store.close();
            return dto;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to read IMAP message: " + ex.getMessage());
        }
    }

    public boolean isImapAccount(GmailAccount account) {
        return IMAP_ACCOUNT_MARKER.equals(account.getGoogleUserId());
    }

    private Store openStore(GmailAccount account) throws Exception {
        return openStore(account.getEmail(), encryptionService.decrypt(account.getEncryptedRefreshToken()));
    }

    private Store openStore(String email, String password) throws Exception {
        Properties props = new Properties();
        props.put("mail.store.protocol", "imaps");
        props.put("mail.imaps.host", "imap.gmail.com");
        props.put("mail.imaps.port", "993");
        props.put("mail.imaps.ssl.enable", "true");
        props.put("mail.imaps.connectiontimeout", "8000");
        props.put("mail.imaps.timeout", "12000");
        props.put("mail.imaps.writetimeout", "8000");
        Session session = Session.getInstance(props);
        Store store = session.getStore("imaps");
        store.connect("imap.gmail.com", email, password.replace(" ", ""));
        return store;
    }

    private Folder openFolder(Store store, String label) throws Exception {
        Folder folder = store.getFolder("SPAM".equals(label) ? "[Gmail]/Spam" : "INBOX");
        if (!folder.exists() && "SPAM".equals(label)) {
            folder = store.getFolder("[Google Mail]/Spam");
        }
        folder.open(Folder.READ_ONLY);
        return folder;
    }

    private GmailMessageDto toDto(GmailAccount account, String label, Message message) throws Exception {
        List<String> authResults = headers(message, "Authentication-Results");
        String domain = senderDomain(addresses(message.getFrom()));
        String ip = EmailAuthParser.senderIp(headers(message, "Received-SPF"), authResults, headers(message, "Received"));
        return new GmailMessageDto(
                String.valueOf(message.getMessageNumber()),
                account.getId(),
                account.getEmail(),
                "",
                label,
                addresses(message.getFrom()),
                domain,
                ip == null ? List.of() : List.of(ip),
                subject(message),
                snippet(extractText(message)),
                receivedAt(message),
                message.isSet(Flags.Flag.SEEN),
                EmailAuthParser.parse(authResults, domain)
        );
    }

    private List<String> headers(Message message, String name) throws Exception {
        String[] values = message.getHeader(name);
        return values == null ? List.of() : List.of(values);
    }

    private boolean matches(GmailMessageDto message, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String q = query.toLowerCase();
        return (message.sender() != null && message.sender().toLowerCase().contains(q))
                || (message.subject() != null && message.subject().toLowerCase().contains(q));
    }

    private String addresses(jakarta.mail.Address[] addresses) {
        if (addresses == null || addresses.length == 0) {
            return "";
        }
        List<String> values = new ArrayList<>();
        for (jakarta.mail.Address address : addresses) {
            if (address instanceof InternetAddress internetAddress) {
                values.add(internetAddress.toUnicodeString());
            } else {
                values.add(address.toString());
            }
        }
        return String.join(", ", values);
    }

    private String subject(Message message) throws Exception {
        String subject = message.getSubject();
        return subject == null || subject.isBlank() ? "(No subject)" : MimeUtility.decodeText(subject);
    }

    private String senderDomain(String sender) {
        if (sender == null || sender.isBlank()) {
            return "";
        }
        Matcher matcher = EMAIL_DOMAIN_PATTERN.matcher(sender);
        return matcher.find() ? matcher.group(1).toLowerCase() : "";
    }

    private Instant receivedAt(Message message) throws Exception {
        Instant serverDate = message.getReceivedDate() == null ? null : message.getReceivedDate().toInstant();
        return ArrivalTime.of(headers(message, "Received"), serverDate);
    }

    private String snippet(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 180 ? text : text.substring(0, 180);
    }

    private String extractText(Object part) throws Exception {
        if (part instanceof Message message) {
            if (message.isMimeType("text/plain")) {
                return String.valueOf(message.getContent());
            }
            if (message.isMimeType("text/html")) {
                return stripHtml(String.valueOf(message.getContent()));
            }
            if (message.isMimeType("multipart/*")) {
                return extractText(message.getContent());
            }
        }
        if (part instanceof Multipart multipart) {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart bodyPart = multipart.getBodyPart(i);
                if (bodyPart.isMimeType("text/plain")) {
                    text.append(bodyPart.getContent());
                } else if (bodyPart.isMimeType("text/html") && text.isEmpty()) {
                    text.append(stripHtml(String.valueOf(bodyPart.getContent())));
                } else if (bodyPart.isMimeType("multipart/*")) {
                    text.append(extractText(bodyPart.getContent()));
                }
            }
            return text.toString().trim();
        }
        return "";
    }

    private String stripHtml(String html) {
        return html.replaceAll("(?s)<style.*?</style>", " ")
                .replaceAll("(?s)<script.*?</script>", " ")
                .replaceAll("<[^>]+>", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }
}
