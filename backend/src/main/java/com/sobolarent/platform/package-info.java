/**
 * Cross-cutting technical building blocks shared by every feature module: errors, security,
 * audit, time, validation, web, persistence, idempotency, settings, rate limiting, storage,
 * antivirus, media and small support utilities.
 *
 * <p>An OPEN module: feature modules may use any of its sub-packages. It must never depend on a
 * feature module (verified by {@code ApplicationArchitectureTest}).
 */
@ApplicationModule(displayName = "Platform", type = ApplicationModule.Type.OPEN)
package com.sobolarent.platform;

import org.springframework.modulith.ApplicationModule;
