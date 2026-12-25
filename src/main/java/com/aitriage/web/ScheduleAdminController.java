package com.aitriage.web;

import com.aitriage.common.ApiResponse;
import com.aitriage.service.ScheduleService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/schedules")
public class ScheduleAdminController {

    private final ScheduleService scheduleService;

    public ScheduleAdminController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @PutMapping("/{id}")
    public ApiResponse<ScheduleService.ScheduleUpdateResponse> update(
            @PathVariable("id") Long id,
            @RequestBody ScheduleService.UpdateRequest request) {
        return ApiResponse.ok(scheduleService.update(id, request));
    }
}
