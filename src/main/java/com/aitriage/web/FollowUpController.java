package com.aitriage.web;

import com.aitriage.common.ApiResponse;
import com.aitriage.service.FollowUpService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/follow-ups")
public class FollowUpController {

    private final FollowUpService followUpService;

    public FollowUpController(FollowUpService followUpService) {
        this.followUpService = followUpService;
    }

    @PostMapping
    public ApiResponse<FollowUpService.FollowUpResponse> submit(
            @RequestBody FollowUpService.FollowUpRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        FollowUpService.FollowUpRequest merged = new FollowUpService.FollowUpRequest(
                request.appointmentId(),
                request.advice(),
                request.nextVisitHint(),
                request.scheduleId(),
                idempotencyKey == null || idempotencyKey.isBlank() ? request.idempotencyKey() : idempotencyKey
        );
        return ApiResponse.ok(followUpService.submit(merged));
    }
}
