package com.glag.gmaildashboard.service;

import com.glag.gmaildashboard.config.AppProperties;
import com.glag.gmaildashboard.dto.GoogleConfigStatusDto;
import com.glag.gmaildashboard.entity.GmailAccount;
import com.glag.gmaildashboard.entity.GmailAccountStatus;
import com.glag.gmaildashboard.exception.ApiException;
import com.glag.gmaildashboard.repository.GmailAccountRepository;
import com.google.api.client.auth.oauth2.AuthorizationCodeFlow;
import com.google.api.client.auth.oauth2.AuthorizationCodeRequestUrl;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.jackson2.JacksonFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Service
public class GoogleOAuthService {
    private static final JsonFactory JSON_FACTORY = JacksonFactory.getDefaultInstance();
    private static final List<String> SCOPES = List.of(
            "https://www.googleapis.com/auth/gmail.readonly",
            "https://www.googleapis.com/auth/userinfo.email",
            "openid"
    );

    private final AppProperties properties;
    private final GmailAccountRepository accountRepository;
    private final EncryptionService encryptionService;
    private final GoogleOAuthConfigService configService;
    private final RestTemplate restTemplate = new RestTemplate();

    public GoogleOAuthService(
            AppProperties properties,
            GmailAccountRepository accountRepository,
            EncryptionService encryptionService,
            GoogleOAuthConfigService configService
    ) {
        this.properties = properties;
        this.accountRepository = accountRepository;
        this.encryptionService = encryptionService;
        this.configService = configService;
    }

    public String buildAuthorizationUrl() {
        return buildAuthorizationUrl(null);
    }

    public String buildAuthorizationUrl(String state) {
        return buildAuthorizationUrl(state, null);
    }

    public String buildAuthorizationUrl(String state, String loginHint) {
        ensureGoogleConfig();
        AuthorizationCodeFlow flow = buildFlow();
        AuthorizationCodeRequestUrl url = flow.newAuthorizationUrl()
                .setRedirectUri(configService.redirectUri())
                .set("access_type", "offline")
                .set("prompt", "consent")
                .set("include_granted_scopes", "true");
        if (state != null && !state.isBlank()) {
            url.setState(state);
        }
        if (loginHint != null && !loginHint.isBlank()) {
            url.set("login_hint", loginHint);
        }
        return url.build();
    }

    public GoogleConfigStatusDto configStatus() {
        boolean configured = hasGoogleConfig();
        String message = configured
                ? "Google OAuth is configured"
                : "GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET must be configured";
        return new GoogleConfigStatusDto(configured, message);
    }

    @Transactional
    public GmailAccount connectAccount(String code, String requestedEmail) {
        ensureGoogleConfig();
        try {
            GoogleTokenResponse tokenResponse = exchangeCodeForToken(code);

            if (tokenResponse.refreshToken() == null || tokenResponse.refreshToken().isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Google did not return a refresh token. Reconnect with consent or revoke the app in Google Account permissions first.");
            }

            GoogleUserInfo userInfo = fetchUserInfo(tokenResponse.accessToken());
            String encryptedRefreshToken = encryptionService.encrypt(tokenResponse.refreshToken());

            GmailAccount account = accountRepository.findByEmail(userInfo.email())
                    .orElseGet(GmailAccount::new);
            account.setRequestedEmail(requestedEmail);
            account.setEmail(userInfo.email());
            account.setGoogleUserId(userInfo.id());
            account.setEncryptedRefreshToken(encryptedRefreshToken);
            account.setActive(true);
            account.setStatus(GmailAccountStatus.ACTIVE);
            return accountRepository.save(account);
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to complete Google OAuth flow: " + ex.getMessage());
        }
    }

    public String frontendRedirect(String status, String email) {
        StringBuilder target = new StringBuilder(properties.frontendUrl()).append("/?oauth=").append(status);
        if (email != null && !email.isBlank()) {
            target.append("&email=").append(URLEncoder.encode(email, StandardCharsets.UTF_8));
        }
        return target.toString();
    }

    private AuthorizationCodeFlow buildFlow() {
        try {
            return new GoogleAuthorizationCodeFlow.Builder(
                    GoogleNetHttpTransport.newTrustedTransport(),
                    JSON_FACTORY,
                    configService.clientId(),
                    configService.clientSecret(),
                    SCOPES
            ).build();
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to initialize Google OAuth client");
        }
    }

    private GoogleTokenResponse exchangeCodeForToken(String code) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
        body.add("code", code);
        body.add("client_id", configService.clientId());
        body.add("client_secret", configService.clientSecret());
        body.add("redirect_uri", configService.redirectUri());
        body.add("grant_type", "authorization_code");

        @SuppressWarnings("unchecked")
        Map<String, Object> response = restTemplate.postForObject(
                "https://oauth2.googleapis.com/token",
                new HttpEntity<>(body, headers),
                Map.class
        );
        if (response == null || response.get("access_token") == null) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Google token response is empty");
        }
        return new GoogleTokenResponse(
                String.valueOf(response.get("access_token")),
                response.get("refresh_token") == null ? null : String.valueOf(response.get("refresh_token"))
        );
    }

    @SuppressWarnings("unchecked")
    private GoogleUserInfo fetchUserInfo(String accessToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        Map<String, Object> response = restTemplate.exchange(
                "https://www.googleapis.com/oauth2/v2/userinfo",
                org.springframework.http.HttpMethod.GET,
                new HttpEntity<>(headers),
                Map.class
        ).getBody();
        String email = String.valueOf(response.get("email"));
        String id = String.valueOf(response.get("id"));
        if (email == null || email.isBlank() || "null".equals(email)) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to read Gmail account email from Google");
        }
        return new GoogleUserInfo(id, email);
    }

    private void ensureGoogleConfig() {
        if (!hasGoogleConfig()) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET must be configured");
        }
    }

    private boolean hasGoogleConfig() {
        return configService.configured();
    }

    private record GoogleUserInfo(String id, String email) {
    }

    private record GoogleTokenResponse(String accessToken, String refreshToken) {
    }
}
