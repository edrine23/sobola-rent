package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.Credential;
import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.StaffInvitation;
import com.sobolarent.identity.domain.StaffInvitationRepository;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.UserStatus;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The invitee chooses a password with the link's token. The account becomes ACTIVE and its email
 * verified (the link reached it); the invitee then signs in normally. Every failure is the same
 * {@code INVITATION_INVALID}.
 */
@Component
public class AcceptStaffInvitation {

    public static final String AUDIT_ACTION = "staff.invitation_accepted";

    public record Command(String token, String password) {
        @Override
        public String toString() {
            return "AcceptStaffInvitation.Command[***]";
        }
    }

    private final StaffInvitationRepository invitations;
    private final UserRepository users;
    private final CredentialRepository credentials;
    private final PasswordChecks passwordChecks;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    AcceptStaffInvitation(
            StaffInvitationRepository invitations,
            UserRepository users,
            CredentialRepository credentials,
            PasswordChecks passwordChecks,
            AuditTrail auditTrail,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.invitations = invitations;
        this.users = users;
        this.credentials = credentials;
        this.passwordChecks = passwordChecks;
        this.auditTrail = auditTrail;
        this.clock = clock;
        this.transaction = transaction;
    }

    public void handle(Command command) {
        String tokenHash = TokenHasher.hash(command.token());
        StaffInvitation found = invitations
                .findByTokenHash(tokenHash)
                .filter(invitation -> invitation.isUsable(clock.now()))
                .orElseThrow(AcceptStaffInvitation::invalid);
        User invitee = users.findById(found.getUserId())
                .filter(user -> user.getStatus() == UserStatus.INVITED)
                .orElseThrow(AcceptStaffInvitation::invalid);
        // bcrypt work, before the transaction opens
        String hash = passwordChecks.hashFirstPassword(invitee, command.password());

        transaction.executeWithoutResult(status -> {
            Instant now = clock.now();
            StaffInvitation invitation = invitations
                    .findByTokenHashForUpdate(tokenHash)
                    .filter(candidate -> candidate.isUsable(now))
                    .orElseThrow(AcceptStaffInvitation::invalid);
            User user = users.findById(invitation.getUserId()).orElseThrow(AcceptStaffInvitation::invalid);
            if (!user.acceptInvitation(now)) {
                throw invalid();
            }
            invitation.end(StaffInvitation.EndReason.ACCEPTED, now);
            credentials.save(new Credential(user.getId(), hash, now, false));
            auditTrail.record(
                    Actor.user(user.getId()),
                    AUDIT_ACTION,
                    "USER",
                    user.getId().toString(),
                    Map.of("invitedBy", invitation.getInvitedBy().toString()));
        });
    }

    static ApiException invalid() {
        return new ApiException.BusinessRuleViolation(
                IdentityErrorCode.INVITATION_INVALID,
                "This invitation link is not valid any more. Ask an administrator for a new one.");
    }
}
