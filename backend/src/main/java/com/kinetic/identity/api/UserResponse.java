package com.kinetic.identity.api;

import com.kinetic.identity.domain.UserAccount;
import com.kinetic.media.api.MediaUrls;

import java.time.Instant;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String displayName,
        String email,
        String avatarUrl,
        Instant createdAt
) {

    public static UserResponse from(UserAccount account) {
        return new UserResponse(
                account.id(),
                account.displayName(),
                account.email(),
                MediaUrls.avatarUrl(account.avatarMediaId()),
                account.createdAt()
        );
    }
}
