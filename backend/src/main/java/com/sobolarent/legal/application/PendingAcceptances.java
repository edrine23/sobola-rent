package com.sobolarent.legal.application;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.persistence.LegalRecordStore;
import java.time.Duration;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Which every-member documents (Terms of Service, Privacy Notice) a member still has to accept
 * before using the API. The terms gate asks on every signed-in request, so each answer is cached
 * for 30 seconds: a material change that takes effect reaches everyone within that time, and
 * accepting clears the member's entry once the acceptance is committed. The gate never asks about
 * staff.
 */
@Component
public class PendingAcceptances {

    static final Duration CACHE_TTL = Duration.ofSeconds(30);

    private final PublishedVersions versions;
    private final LegalRecordStore records;
    private final Cache<UUID, Set<LegalDocumentType>> cache = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(CACHE_TTL)
            .build();

    PendingAcceptances(PublishedVersions versions, LegalRecordStore records) {
        this.versions = versions;
        this.records = records;
    }

    /** Empty when nothing is pending. */
    public Set<LegalDocumentType> requiredFor(UUID userId) {
        return cache.get(userId, this::compute);
    }

    /** Without the cache: for an answer right after an acceptance, before it is committed. */
    Set<LegalDocumentType> compute(UUID userId) {
        Set<LegalDocumentType> required = EnumSet.noneOf(LegalDocumentType.class);
        Arrays.stream(LegalDocumentType.values())
                .filter(LegalDocumentType::everyMember)
                .forEach(type -> {
                    Optional<Integer> needed = versions.required(type);
                    if (needed.isPresent()
                            && records.highestAccepted(userId, type)
                                    .filter(accepted -> accepted >= needed.get())
                                    .isEmpty()) {
                        required.add(type);
                    }
                });
        return Set.copyOf(required);
    }

    /** After the acceptance commits, so a request running meanwhile cannot cache the old answer again. */
    void evictAfterCommit(UUID userId) {
        afterCommit(() -> cache.invalidate(userId));
    }

    /** A version took effect when it was published: everyone's answer may have changed. */
    void evictAllAfterCommit() {
        afterCommit(cache::invalidateAll);
    }

    /** Forgets every answer at once (tests that move a version's date). */
    public void evictAll() {
        cache.invalidateAll();
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
