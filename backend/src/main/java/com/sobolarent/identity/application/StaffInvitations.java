package com.sobolarent.identity.application;

import com.sobolarent.identity.config.IdentityProperties;
import com.sobolarent.identity.domain.StaffInvitation;
import com.sobolarent.identity.domain.StaffInvitationRepository;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserStatus;
import com.sobolarent.platform.support.TokenGenerator;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends and ends staff invitations. The token travels in the URL fragment (after {@code #}):
 * browsers never send the fragment to a server, so it stays out of web-server logs and Referer
 * headers.
 */
@Component
class StaffInvitations {

    private final StaffInvitationRepository invitations;
    private final IdentityMessages messages;
    private final IdentityProperties properties;
    private final BusinessClock clock;

    StaffInvitations(
            StaffInvitationRepository invitations,
            IdentityMessages messages,
            IdentityProperties properties,
            BusinessClock clock) {
        this.invitations = invitations;
        this.messages = messages;
        this.properties = properties;
        this.clock = clock;
    }

    /** A new link for {@code invitee}; the previous one stops working. */
    @Transactional(propagation = Propagation.MANDATORY)
    void send(User invitee, UUID invitedBy) {
        Instant now = clock.now();
        invitations.endOpen(invitee.getId(), StaffInvitation.EndReason.REPLACED, now);
        String token = TokenGenerator.newToken();
        StaffInvitation invitation = invitations.save(
                new StaffInvitation(UuidV7.generate(now), invitee.getId(), TokenHasher.hash(token), invitedBy, now));
        messages.staffInvitation(
                invitee.getId(),
                invitee.getEmail(),
                invitee.getFirstName(),
                properties.staffInvitationUrl() + "#token=" + token,
                invitation.getExpiresAt());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void revoke(UUID userId) {
        invitations.endOpen(userId, StaffInvitation.EndReason.REVOKED, clock.now());
    }

    /** An INVITED account whose link can still be used. */
    boolean isPending(User user) {
        return user.getStatus() == UserStatus.INVITED && invitations.hasUsable(user.getId(), clock.now());
    }
}
