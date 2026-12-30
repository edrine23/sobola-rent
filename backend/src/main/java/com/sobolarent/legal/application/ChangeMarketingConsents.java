package com.sobolarent.legal.application;

import com.sobolarent.legal.domain.ConsentType;
import com.sobolarent.legal.persistence.LegalRecordStore;
import com.sobolarent.platform.audit.RequestMetadata;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.support.AdvisoryLocks;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Marketing consents: off until the member turns them on, and turning one off is as easy. Only a
 * real change is recorded, so the history reads as a list of decisions.
 */
@Component
public class ChangeMarketingConsents {

    static final String SOURCE_SETTINGS = "SETTINGS";

    private final LegalRecordStore records;
    private final AdvisoryLocks locks;
    private final CurrentUser currentUser;
    private final BusinessClock clock;

    ChangeMarketingConsents(
            LegalRecordStore records, AdvisoryLocks locks, CurrentUser currentUser, BusinessClock clock) {
        this.records = records;
        this.locks = locks;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ConsentChoices mine() {
        return choices(currentUser.require().id());
    }

    /** A null leaves that choice as it is. */
    @Transactional
    public ConsentChoices handle(Boolean marketingEmail, Boolean marketingSms) {
        UUID me = currentUser.require().id();
        locks.lock("legal:consents:" + me); // two taps at once must not both record "on"
        change(me, ConsentType.MARKETING_EMAIL, marketingEmail);
        change(me, ConsentType.MARKETING_SMS, marketingSms);
        return choices(me);
    }

    private void change(UUID userId, ConsentType type, Boolean wanted) {
        if (wanted == null || records.currentConsent(userId, type) == wanted) {
            return;
        }
        Instant now = clock.now();
        records.insertConsent(
                UuidV7.generate(now), userId, type, wanted, now, SOURCE_SETTINGS, RequestMetadata.current());
    }

    private ConsentChoices choices(UUID userId) {
        return new ConsentChoices(
                records.currentConsent(userId, ConsentType.MARKETING_EMAIL),
                records.currentConsent(userId, ConsentType.MARKETING_SMS));
    }
}
