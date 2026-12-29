/**
 * Reliable email and SMS: a transactional outbox with retries, priorities, expiry, a daily SMS cap
 * and encrypted content, plus the support view of what was sent to a person.
 *
 * <p>Other modules call {@link com.sobolarent.notifications.NotificationsApi#send} inside the
 * transaction that causes the message. This module depends on the platform only, so any module
 * may use it without a cycle.
 *
 * <p>See {@code docs/features/notifications.md}.
 */
@ApplicationModule(displayName = "Notifications", allowedDependencies = "platform")
package com.sobolarent.notifications;

import org.springframework.modulith.ApplicationModule;
