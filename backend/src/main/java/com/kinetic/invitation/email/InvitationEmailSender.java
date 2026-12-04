package com.kinetic.invitation.email;

import java.time.Instant;

public interface InvitationEmailSender {

    void sendInvitation(
            String recipientEmail,
            String workspaceName,
            String inviterName,
            String rawToken,
            Instant expiresAt
    );
}
