package com.sobolarent.platform.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A row exists only while an admin has overridden a setting's default. The setting key is the
 * primary key (keys are fixed identifiers). The database keeps the timestamps.
 */
@Getter(AccessLevel.PACKAGE)
@Entity
@Table(name = "setting_override")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class SettingOverride {

    @Id
    @Column(name = "setting_key", nullable = false, updatable = false)
    private String key;

    @Column(name = "value", nullable = false)
    private String value;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    SettingOverride(String key, String value, UUID updatedBy) {
        this.key = key;
        this.value = value;
        this.updatedBy = updatedBy;
    }

    void change(String newValue, UUID newUpdatedBy) {
        this.value = newValue;
        this.updatedBy = newUpdatedBy;
    }
}
