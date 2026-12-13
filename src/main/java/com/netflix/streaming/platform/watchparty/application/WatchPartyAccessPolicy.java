package com.netflix.streaming.platform.watchparty.application;

import com.netflix.streaming.platform.exceptions.APIException;
import com.netflix.streaming.platform.exceptions.ResourceNotFoundException;
import com.netflix.streaming.platform.model.Content;
import com.netflix.streaming.platform.model.MediaType;
import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.repositories.ContentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Enforces Watch Party content eligibility and access rules.
 *
 * <p>ENTITLEMENT INVESTIGATION FINDINGS (Documented Baseline Behavior):
 * The PulseStream codebase does not enforce PlanTier restrictions on content playback.
 * All authenticated users with active accounts are entitled to stream catalog content.
 * Per the Master Implementation Rules, this behavior is preserved without inventing
 * synthetic PlanTier gates.
 */
@Component
public class WatchPartyAccessPolicy {

    @Autowired
    private ContentRepository contentRepository;

    /**
     * Validates that the requested content exists, is active, and is eligible for Watch Party.
     * MVP Requirement: Desktop-only, MOVIE content only (TV series excluded from MVP).
     */
    public Content validateContentEligibility(Long contentId, User user) {
        if (contentId == null) {
            throw new APIException("Content ID is required for Watch Party.");
        }

        Content content = contentRepository.findById(contentId)
                .orElseThrow(() -> new ResourceNotFoundException("Content", "id", contentId));

        if (!content.isActive()) {
            throw new APIException("The selected content is inactive and cannot be used for Watch Party.");
        }

        if (content.getContentType() != MediaType.MOVIE) {
            throw new APIException("Watch Party MVP currently supports movies only. Series will be supported in a future release.");
        }

        // Authenticated user check
        if (user == null || !user.isActive()) {
            throw new APIException("User account is inactive or not authenticated.");
        }

        return content;
    }
}

