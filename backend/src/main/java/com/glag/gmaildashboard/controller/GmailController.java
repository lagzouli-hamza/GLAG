package com.glag.gmaildashboard.controller;

import com.glag.gmaildashboard.dto.GmailMessageDetailDto;
import com.glag.gmaildashboard.dto.GmailMessageDto;
import com.glag.gmaildashboard.service.GmailApiService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/gmail")
public class GmailController {
    private final GmailApiService gmailApiService;

    public GmailController(GmailApiService gmailApiService) {
        this.gmailApiService = gmailApiService;
    }

    @GetMapping("/{accountId}/messages")
    public List<GmailMessageDto> messages(
            @PathVariable Long accountId,
            @RequestParam(defaultValue = "INBOX") String label,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "20") int max
    ) {
        return gmailApiService.getMessages(accountId, label, q, max);
    }

    /** Polled by the dashboard: latest Inbox and Spam messages in one list. */
    @GetMapping("/{accountId}/recent")
    public List<GmailMessageDto> recent(
            @PathVariable Long accountId,
            @RequestParam(defaultValue = "15") int max,
            @RequestParam(defaultValue = "false") boolean reconnect
    ) {
        return gmailApiService.getRecentMessages(accountId, max, reconnect);
    }

    @GetMapping("/{accountId}/messages/{messageId}")
    public GmailMessageDetailDto messageDetail(
            @PathVariable Long accountId,
            @PathVariable String messageId,
            @RequestParam(defaultValue = "INBOX") String label
    ) {
        return gmailApiService.getMessageDetail(accountId, messageId, label);
    }

    @GetMapping("/all/inbox")
    public List<GmailMessageDto> allInbox(
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) String q
    ) {
        return gmailApiService.getAllMessages("INBOX", accountId, q);
    }

    @GetMapping("/all/spam")
    public List<GmailMessageDto> allSpam(
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) String q
    ) {
        return gmailApiService.getAllMessages("SPAM", accountId, q);
    }
}
