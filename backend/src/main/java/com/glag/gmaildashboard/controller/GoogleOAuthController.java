package com.glag.gmaildashboard.controller;

import com.glag.gmaildashboard.dto.GoogleConfigStatusDto;
import com.glag.gmaildashboard.dto.GoogleSettingsDto;
import com.glag.gmaildashboard.dto.GoogleSettingsRequest;
import com.glag.gmaildashboard.dto.GenerateLinkRequest;
import com.glag.gmaildashboard.dto.GenerateLinkResponse;
import com.glag.gmaildashboard.dto.MailboxConnectLinkDto;
import com.glag.gmaildashboard.dto.CreateMailboxLinkRequest;
import com.glag.gmaildashboard.entity.GmailAccount;
import com.glag.gmaildashboard.entity.OAuthState;
import com.glag.gmaildashboard.config.AppProperties;
import com.glag.gmaildashboard.service.GoogleOAuthConfigService;
import com.glag.gmaildashboard.service.GoogleOAuthService;
import com.glag.gmaildashboard.service.MailboxConnectLinkService;
import com.glag.gmaildashboard.service.OAuthStateService;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
@RequestMapping("/api/google")
public class GoogleOAuthController {
    private final GoogleOAuthService googleOAuthService;
    private final GoogleOAuthConfigService configService;
    private final MailboxConnectLinkService linkService;
    private final OAuthStateService stateService;
    private final AppProperties properties;

    public GoogleOAuthController(
            GoogleOAuthService googleOAuthService,
            GoogleOAuthConfigService configService,
            MailboxConnectLinkService linkService,
            OAuthStateService stateService,
            AppProperties properties
    ) {
        this.googleOAuthService = googleOAuthService;
        this.configService = configService;
        this.linkService = linkService;
        this.stateService = stateService;
        this.properties = properties;
    }

    @GetMapping("/connect")
    public ResponseEntity<Void> connect() {
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, googleOAuthService.buildAuthorizationUrl())
                .build();
    }

    @PostMapping("/mailbox-links")
    public MailboxConnectLinkDto createMailboxLink(@Valid @RequestBody CreateMailboxLinkRequest request) {
        return linkService.createLink(request.email());
    }

    @PostMapping("/generate-link")
    public GenerateLinkResponse generateLink(@Valid @RequestBody GenerateLinkRequest request) {
        OAuthState state = stateService.create(request.email().trim());
        String url = googleOAuthService.buildAuthorizationUrl(state.getState(), state.getRequestedEmail());
        return new GenerateLinkResponse(state.getState(), state.getRequestedEmail(), url);
    }

    @GetMapping("/newmailbox/{token}")
    public ResponseEntity<Void> openMailboxLink(@org.springframework.web.bind.annotation.PathVariable String token) {
        if (!configService.configured()) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .header(HttpHeaders.LOCATION, properties.frontendUrl() + "/?oauthConfig=required&mailboxToken=" + token)
                    .build();
        }
        String loginHint = linkService.requestedEmail(token);
        OAuthState state = stateService.create(loginHint);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, googleOAuthService.buildAuthorizationUrl(state.getState(), loginHint))
                .build();
    }

    @GetMapping("/status")
    public GoogleConfigStatusDto status() {
        return googleOAuthService.configStatus();
    }

    @GetMapping("/settings")
    public GoogleSettingsDto settings() {
        return configService.settings();
    }

    @PostMapping("/settings")
    public GoogleSettingsDto saveSettings(@Valid @RequestBody GoogleSettingsRequest request) {
        return configService.save(request);
    }

    @GetMapping("/callback")
    public void callback(
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            HttpServletResponse response
    ) throws IOException {
        if (code == null || code.isBlank()) {
            response.sendRedirect(googleOAuthService.frontendRedirect("error", null));
            return;
        }

        OAuthState oauthState = stateService.requireUnused(state);
        GmailAccount account = googleOAuthService.connectAccount(code, oauthState.getRequestedEmail());
        stateService.markUsed(state);
        response.sendRedirect(googleOAuthService.frontendRedirect("connected", account.getEmail()));
    }
}
