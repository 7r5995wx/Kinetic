package com.kinetic.identity.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class ProfileDtos {

    private ProfileDtos() {
    }

    public record UpdateRequest(
            @NotBlank(message = "Display name is required")
            @Size(max = 100, message = "Display name must be at most 100 characters")
            String displayName
    ) {
        @JsonIgnore
        @AssertTrue(message = "Display name must be between 2 and 100 non-whitespace characters")
        public boolean isDisplayNameValid() {
            if (displayName == null) {
                return true;
            }
            String trimmed = displayName.trim();
            if (trimmed.length() < 2 || trimmed.length() > 100) {
                return false;
            }
            for (int i = 0; i < trimmed.length(); i++) {
                if (Character.isISOControl(trimmed.charAt(i))) {
                    return false;
                }
            }
            return true;
        }
    }
}
