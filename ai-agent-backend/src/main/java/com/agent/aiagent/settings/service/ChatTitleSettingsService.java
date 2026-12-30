package com.agent.aiagent.settings.service;

import com.agent.aiagent.settings.entity.AppSetting;
import com.agent.aiagent.settings.repository.AppSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatTitleSettingsService {

    private static final String KEY = "CHAT_AUTO_TITLE_ENABLED";
    private final AppSettingRepository repository;

    @Transactional(readOnly = true)
    public boolean isEnabled() {
        return repository.findById(KEY)
                .map(AppSetting::getValue)
                .map(Boolean::parseBoolean)
                .orElse(true);
    }

    @Transactional
    public boolean update(boolean enabled) {
        String value = Boolean.toString(enabled);
        AppSetting setting = repository.findById(KEY)
                .orElseGet(() -> new AppSetting(KEY, value));
        setting.updateValue(value);
        repository.save(setting);
        return enabled;
    }
}
