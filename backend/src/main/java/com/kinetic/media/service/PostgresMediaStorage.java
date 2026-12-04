package com.kinetic.media.service;

import com.kinetic.media.domain.MediaAsset;
import com.kinetic.media.domain.MediaPurpose;
import com.kinetic.media.repository.MediaAssetRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public class PostgresMediaStorage implements MediaStorage {

    private final MediaAssetRepository repository;

    public PostgresMediaStorage(MediaAssetRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public MediaAsset store(
            MediaPurpose purpose,
            UUID ownerId,
            UUID uploadedBy,
            ImageProcessingService.ProcessedImage image
    ) {
        MediaAsset asset = new MediaAsset(
                UUID.randomUUID(),
                purpose,
                ownerId,
                uploadedBy,
                image.contentType(),
                image.content().length,
                image.width(),
                image.height(),
                image.content(),
                Instant.now()
        );
        return repository.saveAndFlush(asset);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MediaAsset> findByIdAndPurpose(UUID mediaId, MediaPurpose purpose) {
        return repository.findByIdAndPurpose(mediaId, purpose);
    }

    @Override
    @Transactional
    public void deleteAllForOwner(MediaPurpose purpose, UUID ownerId, UUID keepMediaId) {
        List<MediaAsset> stale = repository.findAllByPurposeAndOwnerId(purpose, ownerId).stream()
                .filter(asset -> keepMediaId == null || !asset.id().equals(keepMediaId))
                .toList();
        if (!stale.isEmpty()) {
            repository.deleteAllInBatch(stale);
            repository.flush();
        }
    }
}
