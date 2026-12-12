package com.sobolarent.platform.settings;

import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The one way to read and change runtime settings. Modules call {@link #get(SettingDefinition)};
 * the admin screens (a later milestone) call {@link #set}, {@link #reset} and {@link #list()}.
 *
 * <p>Every change and reset is written to the audit trail with the old and new value.
 *
 * <p>Reads are cached briefly ({@link SettingOverrideCache}). A change clears the cache only after
 * its transaction commits: a reader in the gap cannot re-cache the old value, and a rolled-back
 * change leaves the cache alone.
 */
@Slf4j
@Component
public class Settings {

    public static final String ACTION_CHANGED = "setting.changed";
    public static final String ACTION_RESET = "setting.reset";
    private static final String TARGET_TYPE = "SETTING";

    private final SettingDefinitionRegistry registry;
    private final SettingOverrideRepository repository;
    private final SettingOverrideCache cache;
    private final AuditTrail auditTrail;

    Settings(
            SettingDefinitionRegistry registry,
            SettingOverrideRepository repository,
            SettingOverrideCache cache,
            AuditTrail auditTrail) {
        this.registry = registry;
        this.repository = repository;
        this.cache = cache;
        this.auditTrail = auditTrail;
    }

    /** The admin's override if there is a valid one, otherwise the default from code. */
    public <T> T get(SettingDefinition<T> definition) {
        requireRegistered(definition);
        Optional<String> raw = cache.get(definition.key(), this::loadOverride);
        if (raw.isEmpty()) {
            return definition.defaultValue();
        }
        try {
            return definition.parse(raw.get());
        } catch (IllegalArgumentException ex) {
            log.warn(
                    "Stored value for setting {} is invalid ({}); using the default",
                    definition.key(),
                    ex.getMessage());
            return definition.defaultValue();
        }
    }

    /** @throws ApiException.BadRequest if the value breaks the setting's rules */
    @Transactional
    public <T> void set(SettingDefinition<T> definition, T value, Actor actor) {
        requireRegistered(definition);
        String formatted;
        try {
            definition.type().validate(value);
            formatted = definition.format(value);
        } catch (IllegalArgumentException ex) {
            throw new ApiException.BadRequest(
                    CommonErrorCode.REQUEST_INVALID, "Invalid value for " + definition.key() + ": " + ex.getMessage());
        }
        Optional<SettingOverride> existing = repository.findById(definition.key());
        if (existing.isPresent() && existing.get().getValue().equals(formatted)) {
            return; // nothing changes, so nothing to write or audit
        }
        String oldValue = existing.map(SettingOverride::getValue).orElseGet(definition::defaultAsText);
        if (existing.isPresent()) {
            existing.get().change(formatted, actor.id());
        } else {
            repository.save(new SettingOverride(definition.key(), formatted, actor.id()));
        }
        auditTrail.record(
                actor, ACTION_CHANGED, TARGET_TYPE, definition.key(), Map.of("old", oldValue, "new", formatted));
        evictAfterCommit(definition.key());
    }

    /** Removes the override, so the default from code applies again. */
    @Transactional
    public void reset(SettingDefinition<?> definition, Actor actor) {
        requireRegistered(definition);
        Optional<SettingOverride> existing = repository.findById(definition.key());
        if (existing.isEmpty()) {
            return;
        }
        String oldValue = existing.get().getValue();
        repository.delete(existing.get());
        auditTrail.record(
                actor,
                ACTION_RESET,
                TARGET_TYPE,
                definition.key(),
                Map.of("old", oldValue, "new", definition.defaultAsText()));
        evictAfterCommit(definition.key());
    }

    /** Every registered setting with its default and current value, sorted by key. */
    @Transactional(readOnly = true)
    public List<SettingView> list() {
        Map<String, String> stored = repository.findAll().stream()
                .collect(Collectors.toMap(SettingOverride::getKey, SettingOverride::getValue));
        return registry.all().stream()
                .sorted(Comparator.comparing(SettingDefinition::key))
                .map(definition -> new SettingView(
                        definition.key(),
                        definition.type().label(),
                        definition.description(),
                        definition.defaultAsText(),
                        stored.getOrDefault(definition.key(), definition.defaultAsText()),
                        stored.containsKey(definition.key())))
                .toList();
    }

    private Optional<String> loadOverride(String key) {
        return repository.findById(key).map(SettingOverride::getValue);
    }

    private void requireRegistered(SettingDefinition<?> definition) {
        SettingDefinition<?> registered = registry.find(definition.key())
                .orElseThrow(() -> new IllegalArgumentException("Setting is not registered: " + definition.key()));
        if (!registered.type().equals(definition.type())) {
            throw new IllegalArgumentException("Setting " + definition.key() + " is registered with a different type");
        }
    }

    private void evictAfterCommit(String key) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cache.evict(key);
                }
            });
        } else {
            cache.evict(key);
        }
    }
}
