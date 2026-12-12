package com.sobolarent.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Sign-in identifiers, refresh token states and session lifetimes. */
class IdentityDomainTest {

    private static final Instant T0 = Instant.parse("2026-06-01T08:00:00Z");
    private static final Duration GRACE = Duration.ofSeconds(30);

    @Test
    void emailsAreRecognisedAndLowerCased() {
        assertThat(LoginIdentifier.parse("  Jane.Akello@Example.COM "))
                .isEqualTo(new LoginIdentifier.Email("jane.akello@example.com"));
    }

    @Test
    void ugandanMobilesInAnyCommonSpellingBecomeOneForm() {
        LoginIdentifier.Phone expected = new LoginIdentifier.Phone("+256772123456");
        assertThat(LoginIdentifier.parse("0772123456")).isEqualTo(expected);
        assertThat(LoginIdentifier.parse("+256772123456")).isEqualTo(expected);
        assertThat(LoginIdentifier.parse("+256 772 123 456")).isEqualTo(expected);
    }

    @Test
    void anythingElseMatchesNoAccount() {
        assertThat(LoginIdentifier.parse(null)).isInstanceOf(LoginIdentifier.Unusable.class);
        assertThat(LoginIdentifier.parse("   ")).isInstanceOf(LoginIdentifier.Unusable.class);
        assertThat(LoginIdentifier.parse("jane")).isInstanceOf(LoginIdentifier.Unusable.class);
        assertThat(LoginIdentifier.parse("0392123456")).isInstanceOf(LoginIdentifier.Unusable.class);
    }

    private static RefreshToken token(Instant issuedAt, Instant expiresAt) {
        return new RefreshToken(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "h",
                issuedAt,
                issuedAt,
                expiresAt,
                null,
                null,
                null);
    }

    @Test
    void aFreshTokenIsValidUntilItExpires() {
        RefreshToken token = token(T0, T0.plus(Duration.ofDays(7)));

        assertThat(token.classify(T0.plus(Duration.ofDays(6)), GRACE)).isEqualTo(RefreshToken.Use.VALID);
        assertThat(token.classify(T0.plus(Duration.ofDays(7)), GRACE)).isEqualTo(RefreshToken.Use.DEAD);
    }

    @Test
    void aRotatedTokenIsToleratedOnlyDuringTheGracePeriod() {
        RefreshToken token = token(T0, T0.plus(Duration.ofDays(7)));
        Instant rotated = T0.plus(Duration.ofHours(1));
        token.rotate(rotated);

        assertThat(token.classify(rotated.plus(GRACE), GRACE)).isEqualTo(RefreshToken.Use.WITHIN_GRACE);
        assertThat(token.classify(rotated.plus(GRACE).plusSeconds(1), GRACE)).isEqualTo(RefreshToken.Use.REUSED);
    }

    @Test
    void rotatingTwiceKeepsTheFirstRotationTime() {
        RefreshToken token = token(T0, T0.plus(Duration.ofDays(7)));
        token.rotate(T0.plusSeconds(10));
        token.rotate(T0.plusSeconds(20));

        assertThat(token.getRotatedAt()).isEqualTo(T0.plusSeconds(10));
    }

    @Test
    void aTokenExpiresAfterTheIdleTimeButNeverAfterTheSessionMaximum() {
        SessionLifetime member = new SessionLifetime(Duration.ofDays(7), Duration.ofDays(30));

        // Early in the session: the idle limit decides.
        assertThat(member.expiryOfTokenIssuedAt(T0, T0)).isEqualTo(T0.plus(Duration.ofDays(7)));
        // Day 28 of a session used every day: only 2 days left, whatever the idle limit says.
        Instant day28 = T0.plus(Duration.ofDays(28));
        assertThat(member.expiryOfTokenIssuedAt(day28, T0)).isEqualTo(T0.plus(Duration.ofDays(30)));
    }

    @Test
    void aLifetimeNeedsAPositiveIdleNoLongerThanTheMaximum() {
        assertThatThrownBy(() -> new SessionLifetime(Duration.ZERO, Duration.ofDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SessionLifetime(Duration.ofDays(8), Duration.ofDays(7)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyActiveAccountsMaySignIn() {
        assertThat(UserStatus.ACTIVE.canSignIn()).isTrue();
        assertThat(UserStatus.SUSPENDED.canSignIn()).isFalse();
        assertThat(UserStatus.DEACTIVATED.canSignIn()).isFalse();
        assertThat(UserStatus.INVITED.canSignIn()).isFalse();
    }
}
