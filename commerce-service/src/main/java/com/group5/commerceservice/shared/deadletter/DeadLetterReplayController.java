package com.group5.commerceservice.shared.deadletter;

import com.group5.common_core.model.ApiResponse;
import com.group5.common_security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class DeadLetterReplayController {
    private final DeadLetterReplayService replays;

    @PostMapping("/api/v1/orders/dead-letters/replay")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<DeadLetterReplayResult> replay(CurrentUser user,
            @Valid @RequestBody DeadLetterReplayRequest request) {
        return ApiResponse.of(replays.replay(request, user.id()));
    }
}
