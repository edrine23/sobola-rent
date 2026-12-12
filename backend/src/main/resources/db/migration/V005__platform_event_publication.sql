-- V005: Spring Modulith event publication registry
--
-- Every event a module publishes is stored here before its listeners run (in the publisher's
-- transaction), so none is lost if the server stops. A row is deleted once its listener
-- completes (spring.modulith.events.completion-mode: delete); rows left behind are retried by
-- PlatformJobs.
--
-- The layout is Spring Modulith 2.2's own (schemas/v2/schema-postgresql.sql in
-- spring-modulith-events-jdbc). On a Modulith upgrade, compare it and add a migration if it changed.
CREATE TABLE event_publication (
    id                     UUID        NOT NULL PRIMARY KEY,
    listener_id            TEXT        NOT NULL,
    event_type             TEXT        NOT NULL,
    serialized_event       TEXT        NOT NULL,
    publication_date       TIMESTAMPTZ NOT NULL,
    completion_date        TIMESTAMPTZ,
    status                 TEXT,
    completion_attempts    INT,
    last_resubmission_date TIMESTAMPTZ
);

CREATE INDEX event_publication_serialized_event_hash_idx ON event_publication USING hash (serialized_event);
CREATE INDEX event_publication_by_completion_date_idx ON event_publication (completion_date);
