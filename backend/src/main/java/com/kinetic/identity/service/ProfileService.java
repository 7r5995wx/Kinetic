package com.kinetic.identity.service;

import com.kinetic.foundation.error.NotFoundException;
import com.kinetic.foundation.security.AuthenticatedUser;
import com.kinetic.identity.api.ProfileDtos;
import com.kinetic.identity.api.UserResponse;
import com.kinetic.identity.domain.UserAccount;
import com.kinetic.identity.repository.UserAccountRepository;
import com.kinetic.media.domain.MediaAsset;
import com.kinetic.media.domain.MediaPurpose;
import com.kinetic.media.service.ImageProcessingService;
import com.kinetic.media.service.MediaStorage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ProfileService {

    private final UserAccountRepository users;
    private final AuthenticatedUser current;
    private final ImageProcessingService imageProcessing;
    private final MediaStorage mediaStorage;

    public ProfileService(
            UserAccountRepository users,
            AuthenticatedUser current,
            ImageProcessingService imageProcessing,
            MediaStorage mediaStorage
    ) {
        this.users = users;
        this.current = current;
        this.imageProcessing = imageProcessing;
        this.mediaStorage = mediaStorage;
    }

    @Transactional(readOnly = true)
    public UserResponse currentProfile() {
        return UserResponse.from(loadCurrentUser());
    }

    @Transactional
    public UserResponse updateProfile(ProfileDtos.UpdateRequest request) {
        UserAccount user = loadCurrentUser();
        String normalized = normalizeDisplayName(request.displayName());
        user.updateDisplayName(normalized);
        users.saveAndFlush(user);
        return UserResponse.from(user);
    }

    @Transactional
    public UserResponse uploadAvatar(MultipartFile file) {
        UserAccount user = loadCurrentUser();
        ImageProcessingService.ProcessedImage processed = imageProcessing.process(file);
        MediaAsset stored = mediaStorage.store(MediaPurpose.USER_AVATAR, user.id(), user.id(), processed);
        user.updateAvatarMediaId(stored.id());
        users.saveAndFlush(user);
        mediaStorage.deleteAllForOwner(MediaPurpose.USER_AVATAR, user.id(), stored.id());
        return UserResponse.from(user);
    }

    @Transactional
    public UserResponse removeAvatar() {
        UserAccount user = loadCurrentUser();
        user.clearAvatar();
        users.saveAndFlush(user);
        mediaStorage.deleteAllForOwner(MediaPurpose.USER_AVATAR, user.id(), null);
        return UserResponse.from(user);
    }

    private UserAccount loadCurrentUser() {
        return users.findById(current.id())
                .orElseThrow(() -> new NotFoundException("User account was not found"));
    }

    private static String normalizeDisplayName(String raw) {
        return raw.trim().replaceAll("\\s{2,}", " ");
    }
}
