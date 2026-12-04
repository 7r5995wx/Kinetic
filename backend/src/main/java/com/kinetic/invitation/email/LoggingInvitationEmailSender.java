package com.kinetic.invitation.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class LoggingInvitationEmailSender implements InvitationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingInvitationEmailSender.class);

    private final String appUrl;

    public LoggingInvitationEmailSender(@Value("${kinetic.app-url:http://localhost:3000}") String appUrl) {
        this.appUrl = appUrl.endsWith("/") ? appUrl.substring(0, appUrl.length() - 1) : appUrl;
    }

    @Override
    public void sendInvitation(
            String recipientEmail,
            String workspaceName,
            String inviterName,
            String rawToken,
            Instant expiresAt
    ) {
        String invitationUrl = appUrl + "/invitations/" + rawToken;
        log.info(
                "Transactional invitation email queued [local/test mode]: to={}, workspace=\"{}\", inviter=\"{}\", expiresAt={}, inviteUrl={}",
                maskEmail(recipientEmail),
                workspaceName,
                inviterName,
                expiresAt,
                maskToken(invitationUrl)
        );
    }

    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return "***";
        }
        int at = email.indexOf('@');
        String name = email.substring(0, at);
        String domain = email.substring(at);
        if (name.length() <= 2) {
            return name.charAt(0) + "***" + domain;
        }
        return name.substring(0, 2) + "***" + domain;
    }

    private String maskToken(String url) {
        int lastSlash = url.lastIndexOf('/');
        if (lastSlash < 0) {
            return "[REDACTED]";
        }
        return url.substring(0, lastSlash + 1) + "[REDACTED]";
    }
}
