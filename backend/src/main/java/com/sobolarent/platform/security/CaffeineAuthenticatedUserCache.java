package com.sobolarent.platform.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** {@link AuthenticatedUserCache} in this server's memory. "No such user" is cached too. */
@Component
class CaffeineAuthenticatedUserCache implements AuthenticatedUserCache {

    private static final AuthenticatedUserLoader NO_USERS = userId -> Optional.empty();

    private final ObjectProvider<AuthenticatedUserLoader> loader;
    private final Cache<UUID, Optional<AuthenticatedUser>> cache;

    CaffeineAuthenticatedUserCache(ObjectProvider<AuthenticatedUserLoader> loader, SecurityProperties properties) {
        this.loader = loader;
        this.cache = Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(properties.userCacheTtl())
                .build();
    }

    @Override
    public Optional<AuthenticatedUser> get(UUID userId) {
        return cache.get(userId, id -> loader.getIfAvailable(() -> NO_USERS).load(id));
    }

    @Override
    public void evict(UUID userId) {
        cache.invalidate(userId);
    }
}
