package com.sobolarent.identity.application;

import com.sobolarent.identity.config.IdentityProperties;
import com.sobolarent.identity.config.IdentitySettings;
import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.VerificationCode;
import com.sobolarent.identity.domain.VerificationCodeRepository;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues and checks one-time codes. Every use case that sends or accepts a code goes through here,
 * so the limits and the hashing live in ONE place.
 *
 * <p>Checking is split in two on purpose:
 *
 * <ol>
 *   <li>{@link #check} runs in its OWN transaction and never uses the code up. A wrong guess is
 *       committed even though the caller is about to fail (the same lesson as login throttling).
 *   <li>{@link #consume} runs inside the caller's transaction, together with the change the code
 *       authorises: the code is used up if and only if that change commits.
 * </ol>
 *
 * In between, the caller may do slow work (bcrypt) without holding a database connection.
 */
@Component
class VerificationCodes {

    static final Duration TTL = Duration.ofMinutes(15);
    static final int MAX_ATTEMPTS = 5;

    /** What issuing produced: a code to send, or how long to wait before asking again. */
    sealed interface Issue {
        record Issued(String code) implements Issue {
            @Override
            public String toString() {
                return "Issued[code=***]";
            }
        }

        record Limited(Duration retryAfter) implements Issue {}
    }

    private final VerificationCodeRepository codes;
    private final Settings settings;
    private final BusinessClock clock;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    VerificationCodes(
            VerificationCodeRepository codes, Settings settings, BusinessClock clock, IdentityProperties properties) {
        this.codes = codes;
        this.settings = settings;
        this.clock = clock;
        this.key =
                new SecretKeySpec(properties.verificationCodeSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /**
     * A new code for {@code target}, ending any live code for the same purpose, unless a send limit
     * says to wait: the per-purpose cooldown, the per-account hourly cap, and for SMS a daily cap per
     * phone number across all accounts and purposes.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Issue issue(UUID userId, VerificationPurpose purpose, DeliveryChannel channel, String target) {
        Instant now = clock.now();

        Duration cooldown = Duration.ofSeconds(settings.get(IdentitySettings.CODE_RESEND_COOLDOWN_SECONDS));
        var last = codes.findFirstByUserIdAndPurposeOrderByCreatedAtDesc(userId, purpose);
        if (last.isPresent() && last.get().getCreatedAt().plus(cooldown).isAfter(now)) {
            return new Issue.Limited(
                    Duration.between(now, last.get().getCreatedAt().plus(cooldown)));
        }
        if (codes.countByUserIdAndPurposeAndCreatedAtAfter(userId, purpose, now.minus(Duration.ofHours(1)))
                >= settings.get(IdentitySettings.CODE_MAX_SENDS_PER_HOUR)) {
            return new Issue.Limited(Duration.ofHours(1));
        }
        if (channel == DeliveryChannel.SMS
                && codes.countByChannelAndTargetAndCreatedAtAfter(channel, target, now.minus(Duration.ofDays(1)))
                        >= settings.get(IdentitySettings.CODE_MAX_SMS_PER_NUMBER_PER_DAY)) {
            return new Issue.Limited(Duration.ofHours(24));
        }

        codes.endLive(userId, purpose, now);
        String code = "%06d".formatted(random.nextInt(1_000_000));
        codes.save(new VerificationCode(
                UuidV7.generate(now), userId, purpose, channel, target, hash(userId, purpose, code), now, TTL));
        return new Issue.Issued(code);
    }

    /** {@link #issue}, answering a limit with 429 {@code VERIFICATION_SEND_LIMIT}. */
    @Transactional(propagation = Propagation.MANDATORY)
    String issueOrRefuse(UUID userId, VerificationPurpose purpose, DeliveryChannel channel, String target) {
        return switch (issue(userId, purpose, channel, target)) {
            case Issue.Issued issued -> issued.code();
            case Issue.Limited limited ->
                throw new ApiException.RateLimited(
                        IdentityErrorCode.VERIFICATION_SEND_LIMIT,
                        "A code was sent recently. Please wait before asking again.",
                        limited.retryAfter());
        };
    }

    /**
     * Compares {@code code} with the live code, counting a wrong guess. Never uses the code up.
     *
     * @throws ApiException.BusinessRuleViolation VERIFICATION_CODE_INVALID (wrong) or
     *     VERIFICATION_CODE_EXPIRED (no usable code)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = ApiException.class)
    void check(UUID userId, VerificationPurpose purpose, String code) {
        VerificationCode live = codes.findLiveForUpdate(userId, purpose).orElseThrow(VerificationCodes::expired);
        switch (live.check(hash(userId, purpose, code), clock.now(), MAX_ATTEMPTS)) {
            case MATCH -> {}
            case WRONG -> throw live.getEndedAt() == null ? invalid() : expired();
            case DEAD -> throw expired();
        }
    }

    /**
     * Uses the code up, in the caller's transaction. Checked again under a row lock, so two
     * concurrent requests cannot both use one code.
     *
     * @return the code, whose {@code target} and {@code channel} say what it proved
     */
    @Transactional(propagation = Propagation.MANDATORY)
    VerificationCode consume(UUID userId, VerificationPurpose purpose, String code) {
        Instant now = clock.now();
        VerificationCode live = codes.findLiveForUpdate(userId, purpose).orElseThrow(VerificationCodes::expired);
        if (live.check(hash(userId, purpose, code), now, MAX_ATTEMPTS) != VerificationCode.Check.MATCH) {
            throw expired();
        }
        live.end(VerificationCode.EndReason.USED, now);
        return live;
    }

    /** HMAC-SHA256, bound to the account and purpose: a code means nothing anywhere else. */
    String hash(UUID userId, VerificationPurpose purpose, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] digest = mac.doFinal((userId + ":" + purpose.name() + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 is required by every Java runtime", ex);
        }
    }

    static ApiException invalid() {
        return new ApiException.BusinessRuleViolation(
                IdentityErrorCode.VERIFICATION_CODE_INVALID, "The code is incorrect.");
    }

    static ApiException expired() {
        return new ApiException.BusinessRuleViolation(
                IdentityErrorCode.VERIFICATION_CODE_EXPIRED,
                "This code has expired or can no longer be used. Request a new one.");
    }
}
