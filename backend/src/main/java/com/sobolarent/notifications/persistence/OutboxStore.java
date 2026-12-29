package com.sobolarent.notifications.persistence;

import com.sobolarent.notifications.MessageChannel;
import com.sobolarent.notifications.MessagePriority;
import com.sobolarent.notifications.domain.MessageStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The SQL of the outbox, in one place. {@code JdbcClient}, not JPA: these are queue operations
 * (claim with {@code SKIP LOCKED}, guarded state changes) that an entity would only obscure.
 *
 * <p>A message is claimed by moving it to SENDING with a lease. The send then happens with no
 * transaction and no row lock held, and the outcome is written by an update guarded on the claim
 * ({@code status = 'SENDING' AND attempts = ?}). If the server dies mid-send the lease runs out and
 * another worker claims it again: delivery is <em>at least once</em>, so a rare duplicate is
 * possible and a lost message is not.
 */
@Component
public class OutboxStore {

    /** A claimed message, ready to be sent. {@code attempts} includes this one. */
    public record Claimed(
            UUID id,
            MessageChannel channel,
            MessagePriority priority,
            String type,
            byte[] payload,
            int attempts,
            Instant expiresAt) {}

    /** What support may see about one message: never the content. */
    public record Entry(
            UUID id,
            String type,
            MessageChannel channel,
            MessagePriority priority,
            String recipient,
            MessageStatus status,
            int attempts,
            Instant createdAt,
            Instant nextAttemptAt,
            Instant expiresAt,
            Instant finishedAt,
            String lastError) {}

    private static final String CLAIMED_COLUMNS = "id, channel, priority, type, payload, attempts, expires_at";

    private static final RowMapper<Claimed> CLAIMED = (rs, row) -> new Claimed(
            rs.getObject("id", UUID.class),
            MessageChannel.valueOf(rs.getString("channel")),
            MessagePriority.valueOf(rs.getString("priority")),
            rs.getString("type"),
            rs.getBytes("payload"),
            rs.getInt("attempts"),
            instant(rs, "expires_at"));

    private static final RowMapper<Entry> ENTRY = (rs, row) -> {
        MessageStatus status = MessageStatus.valueOf(rs.getString("status"));
        return new Entry(
                rs.getObject("id", UUID.class),
                rs.getString("type"),
                MessageChannel.valueOf(rs.getString("channel")),
                MessagePriority.valueOf(rs.getString("priority")),
                rs.getString("recipient_masked"),
                status,
                rs.getInt("attempts"),
                instant(rs, "created_at"),
                status.isFinished() ? null : instant(rs, "next_attempt_at"),
                instant(rs, "expires_at"),
                instant(rs, "finished_at"),
                rs.getString("last_error"));
    };

    private final JdbcClient jdbc;

    OutboxStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(
            UUID id,
            MessageChannel channel,
            MessagePriority priority,
            String type,
            UUID recipientUserId,
            String recipientMasked,
            byte[] payload,
            Instant now,
            Instant expiresAt) {
        jdbc.sql("""
                        INSERT INTO outbound_message (id, channel, priority, type, recipient_user_id, recipient_masked,
                                                      payload, status, attempts, next_attempt_at, expires_at, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)
                        """)
                .params(
                        id,
                        channel.name(),
                        priority.name(),
                        type,
                        recipientUserId,
                        truncate(recipientMasked, 80),
                        payload,
                        ts(now),
                        ts(expiresAt),
                        ts(now))
                .update();
    }

    /** Due messages, CRITICAL first, each claimed by exactly one worker however many run. */
    public List<Claimed> claimDue(int limit, Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                        UPDATE outbound_message m
                           SET status = 'SENDING', attempts = m.attempts + 1, lease_until = ?
                         WHERE m.id IN (
                               SELECT id FROM outbound_message
                                WHERE ((status = 'PENDING' AND next_attempt_at <= ?)
                                       OR (status = 'SENDING' AND lease_until < ?))
                                  AND expires_at > ?
                                ORDER BY CASE priority WHEN 'CRITICAL' THEN 0 ELSE 1 END, next_attempt_at
                                LIMIT ?
                                  FOR UPDATE SKIP LOCKED)
                        RETURNING\s""" + CLAIMED_COLUMNS)
                .params(ts(leaseUntil), ts(now), ts(now), ts(now), limit)
                .query(CLAIMED)
                .list();
    }

    /** The attempt right after commit: only if nobody else has the message yet. */
    public Optional<Claimed> claimOne(UUID id, Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                        UPDATE outbound_message
                           SET status = 'SENDING', attempts = attempts + 1, lease_until = ?
                         WHERE id = ? AND status = 'PENDING' AND next_attempt_at <= ? AND expires_at > ?
                        RETURNING\s""" + CLAIMED_COLUMNS)
                .params(ts(leaseUntil), id, ts(now), ts(now))
                .query(CLAIMED)
                .optional();
    }

    public void markSent(Claimed message, String providerMessageId, Instant now) {
        jdbc.sql("""
                        UPDATE outbound_message
                           SET status = 'SENT', finished_at = ?, payload = NULL, lease_until = NULL,
                               provider_message_id = ?, last_error = NULL
                         WHERE id = ? AND status = 'SENDING' AND attempts = ?
                        """)
                .params(ts(now), truncate(providerMessageId, 200), message.id(), message.attempts())
                .update();
    }

    public void scheduleRetry(Claimed message, Instant nextAttemptAt, String error) {
        jdbc.sql("""
                        UPDATE outbound_message
                           SET status = 'PENDING', lease_until = NULL, next_attempt_at = ?, last_error = ?
                         WHERE id = ? AND status = 'SENDING' AND attempts = ?
                        """)
                .params(ts(nextAttemptAt), truncate(error, 500), message.id(), message.attempts())
                .update();
    }

    /** Held back without using up an attempt (the daily SMS cap). */
    public void postpone(Claimed message, Instant nextAttemptAt, String reason) {
        jdbc.sql("""
                        UPDATE outbound_message
                           SET status = 'PENDING', lease_until = NULL, next_attempt_at = ?, last_error = ?,
                               attempts = attempts - 1
                         WHERE id = ? AND status = 'SENDING' AND attempts = ?
                        """)
                .params(ts(nextAttemptAt), truncate(reason, 500), message.id(), message.attempts())
                .update();
    }

    /** FAILED or EXPIRED: content wiped. */
    public void finish(Claimed message, MessageStatus status, String error, Instant now) {
        if (status != MessageStatus.FAILED && status != MessageStatus.EXPIRED) {
            throw new IllegalArgumentException("finish() is for FAILED or EXPIRED, not " + status);
        }
        jdbc.sql("""
                        UPDATE outbound_message
                           SET status = ?, finished_at = ?, payload = NULL, lease_until = NULL, last_error = ?
                         WHERE id = ? AND status = 'SENDING' AND attempts = ?
                        """)
                .params(status.name(), ts(now), truncate(error, 500), message.id(), message.attempts())
                .update();
    }

    /** Unsent and past their expiry: never delivered late, content wiped. */
    public int expireOverdue(Instant now) {
        return jdbc.sql("""
                        UPDATE outbound_message
                           SET status = 'EXPIRED', finished_at = ?, payload = NULL, lease_until = NULL
                         WHERE expires_at <= ? AND (status = 'PENDING' OR (status = 'SENDING' AND lease_until < ?))
                        """).params(ts(now), ts(now), ts(now)).update();
    }

    public int deleteFinishedBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM outbound_message WHERE finished_at < ?")
                .param(ts(cutoff))
                .update();
    }

    public long countSmsSentSince(Instant since) {
        return jdbc.sql("""
                        SELECT count(*) FROM outbound_message
                         WHERE channel = 'SMS' AND status = 'SENT' AND finished_at >= ?
                        """).param(ts(since)).query(Long.class).single();
    }

    /** One person's messages, newest first ({@code ascending} flips it). */
    public List<Entry> findByUser(UUID userId, boolean ascending, int limit, long offset) {
        String direction = ascending ? "ASC" : "DESC";
        return jdbc.sql("""
                        SELECT id, type, channel, priority, recipient_masked, status, attempts, created_at,
                               next_attempt_at, expires_at, finished_at, last_error
                          FROM outbound_message
                         WHERE recipient_user_id = ?
                         ORDER BY created_at %s, id ASC
                         LIMIT ? OFFSET ?
                        """.formatted(direction))
                .params(userId, limit, offset)
                .query(ENTRY)
                .list();
    }

    public long countByUser(UUID userId) {
        return jdbc.sql("SELECT count(*) FROM outbound_message WHERE recipient_user_id = ?")
                .param(userId)
                .query(Long.class)
                .single();
    }

    private static OffsetDateTime ts(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
