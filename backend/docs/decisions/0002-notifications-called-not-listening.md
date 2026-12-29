# 0002: Modules call notifications; notifications listens to no one

- Status: accepted
- Date: 2026-12-29

## Context
`plan.md` drew notifications as depending on identity, and M4 asked for "a listener for module
events". But identity must send verification codes and password-reset codes through
notifications (M5), and later modules (tenancy reminders, subscriptions) will too. If
notifications listened to their events it would depend on all of them, and any of them calling
notifications back would be a cycle. Events would also carry the one-time code, and Modulith
stores event payloads unencrypted in `event_publication` until the listener finishes.

## Decision
- `notifications` depends on `platform` only (`allowedDependencies = "platform"`).
- Other modules call `NotificationsApi.send(OutboundMessage)` inside their own transaction. The
  outbox row commits or rolls back with their change, and its content is encrypted at once.
- The text is rendered by notifications from `messages.properties` keys named after the message
  type, so callers pass only the type and arguments, never text.
- The admin view needs the target's staff level for the hierarchy check. It reads it through the
  platform's `AuthenticatedUserLoader` (implemented by identity), not through an identity API.

## Consequences
- Any module may send messages without a cycle; the dependency graph stays a tree with
  notifications as a leaf above platform.
- A module that wants a message for one of its own events calls the API from the use case (or
  from its own listener), so the decision of what to send stays with the module that owns the
  event.
- If notifications ever needs to react to events itself (M18 in-app inbox), it can listen to
  events of modules that do not call it, or those modules publish to it through the API.
