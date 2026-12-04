package com.kinetic.media.api;

import com.kinetic.foundation.error.NotFoundException;
import com.kinetic.foundation.security.AuthenticatedUser;
import com.kinetic.media.domain.MediaAsset;
import com.kinetic.media.domain.MediaPurpose;
import com.kinetic.media.service.MediaStorage;
import com.kinetic.workspace.repository.WorkspaceMembershipRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/media")
public class MediaRetrievalController {

    private final MediaStorage mediaStorage;
    private final AuthenticatedUser current;
    private final WorkspaceMembershipRepository memberships;

    public MediaRetrievalController(
            MediaStorage mediaStorage,
            AuthenticatedUser current,
            WorkspaceMembershipRepository memberships
    ) {
        this.mediaStorage = mediaStorage;
        this.current = current;
        this.memberships = memberships;
    }

    @GetMapping("/avatars/{mediaId}")
    public ResponseEntity<byte[]> avatar(@PathVariable UUID mediaId) {
        MediaAsset asset = mediaStorage.findByIdAndPurpose(mediaId, MediaPurpose.USER_AVATAR)
                .orElseThrow(() -> new NotFoundException("Avatar was not found"));

        UUID requesterId = current.id();
        if (!asset.ownerId().equals(requesterId)
                && !memberships.existsSharedWorkspace(requesterId, asset.ownerId())) {
            throw new NotFoundException("Avatar was not found");
        }

        return MediaResponseHelper.binaryImage(asset);
    }
}
