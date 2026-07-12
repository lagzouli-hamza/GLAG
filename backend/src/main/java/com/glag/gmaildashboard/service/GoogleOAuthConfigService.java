package com.glag.gmaildashboard.service;

import com.glag.gmaildashboard.config.AppProperties;
import com.glag.gmaildashboard.dto.GoogleSettingsDto;
import com.glag.gmaildashboard.dto.GoogleSettingsRequest;
import com.glag.gmaildashboard.entity.AppSetting;
import com.glag.gmaildashboard.repository.AppSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GoogleOAuthConfigService {
    private static final String CLIENT_ID = "google.client-id";
    private static final String CLIENT_SECRET = "google.client-secret";
    private static final String REDIRECT_URI = "google.redirect-uri";

    private final AppProperties properties;
    private final AppSettingRepository settingRepository;
    private final EncryptionService encryptionService;

    public GoogleOAuthConfigService(
            AppProperties properties,
            AppSettingRepository settingRepository,
            EncryptionService encryptionService
    ) {
        this.properties = properties;
        this.settingRepository = settingRepository;
        this.encryptionService = encryptionService;
    }

    @Transactional(readOnly = true)
    public String clientId() {
        return settingRepository.findById(CLIENT_ID)
                .map(AppSetting::getValue)
                .filter(value -> !value.isBlank())
                .orElse(properties.google().clientId());
    }

    @Transactional(readOnly = true)
    public String clientSecret() {
        return settingRepository.findById(CLIENT_SECRET)
                .map(AppSetting::getValue)
                .filter(value -> !value.isBlank())
                .map(encryptionService::decrypt)
                .orElse(properties.google().clientSecret());
    }

    @Transactional(readOnly = true)
    public String redirectUri() {
        return settingRepository.findById(REDIRECT_URI)
                .map(AppSetting::getValue)
                .filter(value -> !value.isBlank())
                .orElse(properties.google().redirectUri());
    }

    @Transactional(readOnly = true)
    public boolean configured() {
        return !clientId().isBlank() && !clientSecret().isBlank();
    }

    @Transactional(readOnly = true)
    public GoogleSettingsDto settings() {
        return new GoogleSettingsDto(configured(), maskClientId(clientId()), redirectUri());
    }

    @Transactional
    public GoogleSettingsDto save(GoogleSettingsRequest request) {
        saveSetting(CLIENT_ID, request.clientId().trim());
        saveSetting(CLIENT_SECRET, encryptionService.encrypt(request.clientSecret().trim()));
        String redirectUri = request.redirectUri() == null || request.redirectUri().isBlank()
                ? properties.google().redirectUri()
                : request.redirectUri().trim();
        saveSetting(REDIRECT_URI, redirectUri);
        return new GoogleSettingsDto(true, maskClientId(request.clientId()), redirectUri);
    }

    private void saveSetting(String key, String value) {
        AppSetting setting = settingRepository.findById(key).orElseGet(AppSetting::new);
        setting.setKey(key);
        setting.setValue(value);
        settingRepository.save(setting);
    }

    private String maskClientId(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return "";
        }
        if (clientId.length() <= 12) {
            return "configured";
        }
        return clientId.substring(0, 6) + "..." + clientId.substring(clientId.length() - 6);
    }
}
