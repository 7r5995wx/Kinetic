package com.kinetic.media.service;

import com.kinetic.media.domain.MediaAsset;
import com.kinetic.media.domain.MediaPurpose;

import java.util.Optional;
import java.util.UUID;

public interface MediaStorage {

    MediaAsset store(
            MediaPurpose purpose,
            UUID ownerId,
            UUID uploadedBy,
            ImageProcessingService.ProcessedImage image
    );

    Optional<MediaAsset> findByIdAndPurpose(UUID mediaId, MediaPurpose purpose);

    void deleteAllForOwner(MediaPurpose purpose, UUID ownerId, UUID keepMediaId);
}
