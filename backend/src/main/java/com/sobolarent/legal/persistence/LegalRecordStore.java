package com.sobolarent.legal.persistence;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.AcceptanceRecord;
import com.sobolarent.legal.domain.AcceptanceSource;
import com.sobolarent.legal.domain.ConsentRecord;
import com.sobolarent.legal.domain.ConsentType;
import com.sobolarent.platform.audit.RequestMetadata;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The two append-only tables, acceptances and consents. Plain SQL, INSERT and SELECT only: the app
 * role may not UPDATE or DELETE them (V016), so there is nothing an entity could usefully do.
 */
@Repository
public class LegalRecordStore {

    private final JdbcClient jdbc;

    LegalRecordStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One accepted version, as it is written. */
    public record NewAcceptance(
            UUID id,
            UUID userId,
            UUID documentId,
            LegalDocumentType type,
            int version,
            String contentSha256,
            Instant acceptedAt,
            AcceptanceSource source,
            RequestMetadata origin) {}

    /** @return false when this person had already accepted this exact version (nothing written) */
    public boolean insertAcceptance(NewAcceptance acceptance) {
        return jdbc.sql("""
                        INSERT INTO legal_acceptance (id, user_id, document_id, document_type, version_no,
                                                      content_sha256, accepted_at, source, ip_address, user_agent,
                                                      client_platform)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (user_id, document_id) DO NOTHING
                        """)
                        .params(
                                acceptance.id(),
                                acceptance.userId(),
                                acceptance.documentId(),
                                acceptance.type().name(),
                                acceptance.version(),
                                acceptance.contentSha256(),
                                utc(acceptance.acceptedAt()),
                                acceptance.source().name(),
                                acceptance.origin().ipAddress(),
                                acceptance.origin().userAgent(),
                                acceptance.origin().clientPlatform())
                        .update()
                == 1;
    }

    /** The highest version of {@code type} this person accepted. */
    public Optional<Integer> highestAccepted(UUID userId, LegalDocumentType type) {
        // ORDER BY ... LIMIT 1 rather than max(): no row at all, not a row holding null, when there is none.
        return jdbc.sql("""
                        SELECT version_no FROM legal_acceptance
                         WHERE user_id = ? AND document_type = ?
                         ORDER BY version_no DESC
                         LIMIT 1
                        """).params(userId, type.name()).query(Integer.class).optional();
    }

    /** Newest first. */
    public List<AcceptanceRecord> acceptances(UUID userId) {
        return jdbc.sql("""
                        SELECT document_type, version_no, content_sha256, accepted_at, source, ip_address,
                               client_platform
                          FROM legal_acceptance
                         WHERE user_id = ?
                         ORDER BY accepted_at DESC, version_no DESC
                        """)
                .param(userId)
                .query((rs, i) -> new AcceptanceRecord(
                        LegalDocumentType.valueOf(rs.getString(1)),
                        rs.getInt(2),
                        rs.getString(3),
                        rs.getObject(4, OffsetDateTime.class).toInstant(),
                        AcceptanceSource.valueOf(rs.getString(5)),
                        rs.getString(6),
                        rs.getString(7)))
                .list();
    }

    public void insertConsent(
            UUID id,
            UUID userId,
            ConsentType type,
            boolean granted,
            Instant at,
            String source,
            RequestMetadata origin) {
        jdbc.sql("""
                        INSERT INTO consent_record (id, user_id, consent_type, granted, recorded_at, source,
                                                    ip_address, user_agent, client_platform)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """)
                .params(
                        id,
                        userId,
                        type.name(),
                        granted,
                        utc(at),
                        source,
                        origin.ipAddress(),
                        origin.userAgent(),
                        origin.clientPlatform())
                .update();
    }

    /** The current choice: the latest row; no row means never given (false). */
    public boolean currentConsent(UUID userId, ConsentType type) {
        return jdbc.sql("""
                        SELECT granted FROM consent_record
                         WHERE user_id = ? AND consent_type = ?
                         ORDER BY recorded_at DESC, id DESC
                         LIMIT 1
                        """)
                .params(userId, type.name())
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    /** Newest first. */
    public List<ConsentRecord> consents(UUID userId) {
        return jdbc.sql("""
                        SELECT consent_type, granted, recorded_at, source, ip_address, client_platform
                          FROM consent_record
                         WHERE user_id = ?
                         ORDER BY recorded_at DESC, id DESC
                        """)
                .param(userId)
                .query((rs, i) -> new ConsentRecord(
                        ConsentType.valueOf(rs.getString(1)),
                        rs.getBoolean(2),
                        rs.getObject(3, OffsetDateTime.class).toInstant(),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6)))
                .list();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
