package com.kinetic.media.repository;

import com.kinetic.media.domain.MediaAsset;
import com.kinetic.media.domain.MediaPurpose;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, UUID> {

    Optional<MediaAsset> findByIdAndPurpose(UUID id, MediaPurpose purpose);

    List<MediaAsset> findAllByPurposeAndOwnerId(MediaPurpose purpose, UUID ownerId);
}
