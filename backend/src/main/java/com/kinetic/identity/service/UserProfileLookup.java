package com.kinetic.identity.service;

import com.kinetic.identity.domain.UserAccount;
import com.kinetic.identity.repository.UserAccountRepository;
import com.kinetic.media.api.MediaUrls;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class UserProfileLookup {

    private final UserAccountRepository users;

    public UserProfileLookup(UserAccountRepository users) {
        this.users = users;
    }

    public Map<UUID, UserSummary> findSummaries(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Set<UUID> distinct = ids.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (distinct.isEmpty()) {
            return Map.of();
        }
        return users.findAllById(distinct).stream()
                .collect(Collectors.toMap(
                        UserAccount::id,
                        u -> new UserSummary(u.displayName(), MediaUrls.avatarUrl(u.avatarMediaId()))
                ));
    }

    public UserSummary findSummary(UUID userId, String fallbackName) {
        if (userId == null) {
            return new UserSummary(fallbackName, null);
        }
        return users.findById(userId)
                .map(u -> new UserSummary(u.displayName(), MediaUrls.avatarUrl(u.avatarMediaId())))
                .orElse(new UserSummary(fallbackName, null));
    }

    public record UserSummary(String displayName, String avatarUrl) {
    }
}
