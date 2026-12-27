package com.aitriage.web;

import com.aitriage.common.ApiResponse;
import com.aitriage.domain.AppointmentStatus;
import com.aitriage.service.AppointmentService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private final AppointmentService appointmentService;

    public AppointmentController(AppointmentService appointmentService) {
        this.appointmentService = appointmentService;
    }

    @PostMapping
    public ApiResponse<AppointmentService.AppointmentView> book(
            @RequestBody BookRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return ApiResponse.ok(appointmentService.book(new AppointmentService.BookCommand(
                request.visitorId(),
                request.scheduleId(),
                request.triageSessionId(),
                request.emergencyOverrideConfirmed(),
                idempotencyKey, request.visitTime()
        )));
    }

    /**
     * 文档表 6-2 未列出预约列表接口，但“我的预约”、医师预约列表、分诊台查询均依赖该能力，
     * 故补充只读列表接口；权限按表 2-2 角色矩阵执行。
     */
    @GetMapping
    public ApiResponse<List<AppointmentService.AppointmentView>> list(
            @RequestParam(value = "date", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value = "deptId", required = false) Long deptId,
            @RequestParam(value = "visitorId", required = false) Long visitorId,
            @RequestParam(value = "status", required = false) AppointmentStatus status) {
        return ApiResponse.ok(appointmentService.list(date, deptId, visitorId, status));
    }

    @PutMapping("/{id}/reschedule")
    public ApiResponse<AppointmentService.AppointmentView> reschedule(
            @PathVariable("id") Long id,
            @RequestBody RescheduleRequest request) {
        return ApiResponse.ok(appointmentService.reschedule(id, request.scheduleId()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<AppointmentService.AppointmentView> cancel(@PathVariable("id") Long id) {
        return ApiResponse.ok(appointmentService.cancel(id));
    }

    @PostMapping("/{id}/checkin")
    public ApiResponse<AppointmentService.CheckinView> checkin(
            @PathVariable("id") Long id,
            @RequestBody(required = false) CheckinRequest request) {
        return ApiResponse.ok(appointmentService.checkin(id, request == null ? null : request.channel()));
    }

    public record BookRequest(Long visitorId, Long scheduleId, Long triageSessionId,
                              Boolean emergencyOverrideConfirmed, String visitTime) {
    }

    public record RescheduleRequest(Long scheduleId) {
    }

    public record CheckinRequest(String channel) {
    }
}
