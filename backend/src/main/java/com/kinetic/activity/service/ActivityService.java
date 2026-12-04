package com.kinetic.activity.service;

import com.kinetic.activity.api.ActivityDtos;
import com.kinetic.activity.domain.WorkspaceActivity;
import com.kinetic.activity.repository.WorkspaceActivityRepository;
import com.kinetic.foundation.security.AuthenticatedUser;
import com.kinetic.identity.service.UserProfileLookup;
import com.kinetic.realtime.event.RealtimeEvent;
import com.kinetic.realtime.event.RealtimeEventPublisher;
import com.kinetic.workspace.service.WorkspaceAccess;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ActivityService {

    private static final int MAX_EXPORT_LIMIT = 1000;

    private final WorkspaceActivityRepository activities;
    private final WorkspaceAccess access;
    private final UserProfileLookup userLookup;
    private final AuthenticatedUser current;
    private final RealtimeEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    public ActivityService(
            WorkspaceActivityRepository activities,
            WorkspaceAccess access,
            UserProfileLookup userLookup,
            AuthenticatedUser current,
            RealtimeEventPublisher eventPublisher,
            ObjectMapper objectMapper
    ) {
        this.activities = activities;
        this.access = access;
        this.userLookup = userLookup;
        this.current = current;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public WorkspaceActivity record(
            UUID workspaceId,
            UUID actorId,
            String type,
            String description,
            UUID projectId,
            UUID taskId
    ) {
        return record(workspaceId, actorId, type, description, projectId, taskId, (String) null);
    }

    @Transactional
    public WorkspaceActivity record(
            UUID workspaceId,
            UUID actorId,
            String type,
            String description,
            UUID projectId,
            UUID taskId,
            Map<String, ?> payloadFields
    ) {
        return record(workspaceId, actorId, type, description, projectId, taskId, serializePayload(payloadFields));
    }

    public static Map<String, Object> payload(String key, Object value) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put(key, value != null ? value : "");
        return fields;
    }

    public static Map<String, Object> payload(String key1, Object value1, String key2, Object value2) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put(key1, value1 != null ? value1 : "");
        fields.put(key2, value2 != null ? value2 : "");
        return fields;
    }

    private String serializePayload(Map<String, ?> fields) {
        if (fields == null || fields.isEmpty()) {
            return null;
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        fields.forEach((k, v) -> normalized.put(k, v != null ? v : ""));
        return objectMapper.writeValueAsString(normalized);
    }

    @Transactional
    public WorkspaceActivity record(
            UUID workspaceId,
            UUID actorId,
            String type,
            String description,
            UUID projectId,
            UUID taskId,
            String payload
    ) {
        WorkspaceActivity activity = WorkspaceActivity.create(
                workspaceId,
                actorId,
                type,
                description,
                projectId,
                taskId,
                payload
        );
        WorkspaceActivity saved = activities.saveAndFlush(activity);
        eventPublisher.publish(RealtimeEvent.of("activity.created", workspaceId, projectId, saved.id(), null));
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<ActivityDtos.View> list(UUID workspaceId, Pageable pageable) {
        access.member(workspaceId, current.id());

        Page<WorkspaceActivity> page = activities.findAllByWorkspaceIdOrderByCreatedAtDescIdDesc(workspaceId, pageable);
        Map<UUID, UserProfileLookup.UserSummary> actors = resolveActorSummaries(page.getContent());

        return page.map(a -> toActivityView(a, actors));
    }

    @Transactional(readOnly = true)
    public List<ActivityDtos.View> exportJson(UUID workspaceId) {
        access.member(workspaceId, current.id());

        Pageable pageable = PageRequest.of(0, MAX_EXPORT_LIMIT, Sort.by("createdAt").descending().and(Sort.by("id").descending()));
        List<WorkspaceActivity> list = activities.findAllByWorkspaceIdOrderByCreatedAtDescIdDesc(workspaceId, pageable).getContent();
        Map<UUID, UserProfileLookup.UserSummary> actors = resolveActorSummaries(list);

        return list.stream()
                .map(a -> toActivityView(a, actors))
                .toList();
    }

    @Transactional(readOnly = true)
    public String exportCsv(UUID workspaceId) {
        List<ActivityDtos.View> records = exportJson(workspaceId);

        StringBuilder sb = new StringBuilder();
        sb.append("id,timestamp,type,actor_name,description,project_id,task_id\n");

        for (ActivityDtos.View r : records) {
            sb.append(escapeCsvCell(r.id() != null ? r.id().toString() : "")).append(",");
            sb.append(escapeCsvCell(r.createdAt() != null ? r.createdAt().toString() : "")).append(",");
            sb.append(escapeCsvCell(r.type())).append(",");
            sb.append(escapeCsvCell(r.actorName())).append(",");
            sb.append(escapeCsvCell(r.description())).append(",");
            sb.append(escapeCsvCell(r.projectId() != null ? r.projectId().toString() : "")).append(",");
            sb.append(escapeCsvCell(r.taskId() != null ? r.taskId().toString() : "")).append("\n");
        }

        return sb.toString();
    }

    public static String escapeCsvCell(String value) {
        if (value == null) {
            return "";
        }
        String clean = value;
        boolean formulaPrefixed = false;
        if (!clean.isEmpty()) {
            int idx = 0;
            while (idx < clean.length() && (clean.charAt(idx) <= ' ' || Character.isWhitespace(clean.charAt(idx)) || Character.isISOControl(clean.charAt(idx)))) {
                idx++;
            }
            char first = clean.charAt(0);
            boolean isDirectTrigger = (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r');
            boolean isFormula = (idx < clean.length() && (clean.charAt(idx) == '=' || clean.charAt(idx) == '+' || clean.charAt(idx) == '-' || clean.charAt(idx) == '@'));

            if (isDirectTrigger || isFormula) {
                clean = "'" + clean;
                formulaPrefixed = true;
            }
        }
        boolean needsQuotes = formulaPrefixed
                || clean.contains(",")
                || clean.contains("\"")
                || clean.contains("\n")
                || clean.contains("\r");

        if (needsQuotes) {
            return "\"" + clean.replace("\"", "\"\"") + "\"";
        }
        return clean;
    }

    private Map<UUID, UserProfileLookup.UserSummary> resolveActorSummaries(List<WorkspaceActivity> list) {
        return userLookup.findSummaries(list.stream().map(WorkspaceActivity::actorId).toList());
    }

    private ActivityDtos.View toActivityView(WorkspaceActivity activity, Map<UUID, UserProfileLookup.UserSummary> actors) {
        if (activity.actorId() == null) {
            return ActivityDtos.View.of(activity, "System", null);
        }
        UserProfileLookup.UserSummary summary = actors.get(activity.actorId());
        if (summary == null) {
            return ActivityDtos.View.of(activity, "Former Member", null);
        }
        return ActivityDtos.View.of(activity, summary.displayName(), summary.avatarUrl());
    }
}
