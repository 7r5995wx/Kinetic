package com.kinetic.media.api;

import java.util.UUID;

public final class MediaUrls {

    private MediaUrls() {
    }

    public static String avatarUrl(UUID mediaId) {
        return mediaId == null ? null : "/api/v1/media/avatars/" + mediaId;
    }

    public static String workspaceLogoUrl(UUID workspaceId, UUID logoMediaId) {
        if (workspaceId == null || logoMediaId == null) {
            return null;
        }
        return "/api/v1/workspaces/" + workspaceId + "/logo?v=" + logoMediaId;
    }
}
