package com.sobolarent.platform.audit;

import java.util.Objects;
import java.util.UUID;

/** Who performed an audited action: a signed-in user, or the system itself (jobs, start-up). */
public record Actor(Type type, UUID id) {

    public enum Type {
        USER,
        SYSTEM
    }

    public Actor {
        Objects.requireNonNull(type, "type");
        if (type == Type.USER && id == null) {
            throw new IllegalArgumentException("A USER actor needs an id");
        }
        if (type == Type.SYSTEM && id != null) {
            throw new IllegalArgumentException("A SYSTEM actor must not have an id");
        }
    }

    public static Actor user(UUID id) {
        return new Actor(Type.USER, id);
    }

    public static Actor system() {
        return new Actor(Type.SYSTEM, null);
    }
}
