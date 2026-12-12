package com.sobolarent.platform.settings;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Every {@link SettingDefinition} bean in the application, by key. Two definitions with the same
 * key stop the app from starting, so a clash between modules is caught at once instead of one
 * silently hiding the other.
 */
@Component
class SettingDefinitionRegistry {

    private final Map<String, SettingDefinition<?>> byKey = new TreeMap<>();

    SettingDefinitionRegistry(ObjectProvider<SettingDefinition<?>> definitions) {
        definitions.orderedStream().forEach(this::register);
    }

    private void register(SettingDefinition<?> definition) {
        if (byKey.putIfAbsent(definition.key(), definition) != null) {
            throw new IllegalStateException("Duplicate setting key: " + definition.key());
        }
    }

    Optional<SettingDefinition<?>> find(String key) {
        return Optional.ofNullable(byKey.get(key));
    }

    Collection<SettingDefinition<?>> all() {
        return Collections.unmodifiableCollection(byKey.values());
    }
}
