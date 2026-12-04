package com.kinetic.activity.api;

import com.kinetic.activity.domain.WorkspaceActivity;

import java.time.Instant;
import java.util.UUID;

public final class ActivityDtos {

    private ActivityDtos() {
    }

    public record View(
            UUID id,
            UUID workspaceId,
            UUID actorId,
            String actorName,
            String actorAvatarUrl,
            String type,
            String description,
            UUID projectId,
            UUID taskId,
            String payload,
            Instant createdAt
    ) {
        public static View of(WorkspaceActivity activity, String actorName, String actorAvatarUrl) {
            return new View(
                    activity.id(),
                    activity.workspaceId(),
                    activity.actorId(),
                    actorName,
                    actorAvatarUrl,
                    activity.type(),
                    activity.description(),
                    activity.projectId(),
                    activity.taskId(),
                    activity.payload(),
                    activity.createdAt()
            );
        }
    }
}
