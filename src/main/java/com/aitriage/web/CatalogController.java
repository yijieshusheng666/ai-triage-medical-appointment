package com.aitriage.web;

import com.aitriage.common.ApiResponse;
import com.aitriage.domain.Period;
import com.aitriage.service.DepartmentService;
import com.aitriage.service.ScheduleService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
public class CatalogController {

    private final DepartmentService departmentService;
    private final ScheduleService scheduleService;

    public CatalogController(DepartmentService departmentService, ScheduleService scheduleService) {
        this.departmentService = departmentService;
        this.scheduleService = scheduleService;
    }

    @GetMapping("/departments/tree")
    public ApiResponse<List<DepartmentService.DepartmentNode>> tree() {
        return ApiResponse.ok(departmentService.tree());
    }

    @GetMapping("/doctors")
    public ApiResponse<List<DepartmentService.DoctorView>> doctors(
            @RequestParam(value = "deptId", required = false) Long deptId) {
        return ApiResponse.ok(departmentService.doctors(deptId));
    }

    @GetMapping("/schedules")
    public ApiResponse<ScheduleService.ScheduleQueryResponse> schedules(
            @RequestParam(value = "date", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value = "deptId", required = false) Long deptId,
            @RequestParam(value = "doctorId", required = false) Long doctorId,
            @RequestParam(value = "period", required = false) Period period) {
        return ApiResponse.ok(scheduleService.query(date, deptId, doctorId, period));
    }
}
