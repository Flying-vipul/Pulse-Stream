package com.netflix.streaming.platform.watchparty.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Returned to the host upon explicit invitation rotation.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RotateInviteResponse {
    private String roomId;
    private String rawInviteToken;
    private String inviteFragment;
}

