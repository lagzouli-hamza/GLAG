package com.glag.gmaildashboard.controller;

import com.glag.gmaildashboard.dto.GmailAccountDto;
import com.glag.gmaildashboard.dto.ImapConnectRequest;
import com.glag.gmaildashboard.entity.GmailAccount;
import com.glag.gmaildashboard.service.GmailAccountService;
import com.glag.gmaildashboard.service.ImapMailService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/imap")
public class ImapController {
    private final ImapMailService imapMailService;
    private final GmailAccountService accountService;

    public ImapController(ImapMailService imapMailService, GmailAccountService accountService) {
        this.imapMailService = imapMailService;
        this.accountService = accountService;
    }

    @PostMapping("/connect")
    public GmailAccountDto connect(@Valid @RequestBody ImapConnectRequest request) {
        GmailAccount account = imapMailService.connect(request.email(), request.appPassword());
        return accountService.toDto(account);
    }
}
