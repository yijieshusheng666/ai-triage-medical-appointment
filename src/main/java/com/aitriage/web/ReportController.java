package com.aitriage.web;

import com.aitriage.common.ApiResponse;
import com.aitriage.common.BizException;
import com.aitriage.service.ReportService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    public ApiResponse<List<ReportService.ReportSummary>> list(
            @RequestParam(value = "visitorId", required = false) Long visitorId) {
        if (visitorId == null) {
            throw BizException.badRequest("请提供就诊人 visitorId");
        }
        return ApiResponse.ok(reportService.list(visitorId));
    }

    @GetMapping("/{id}")
    public ApiResponse<ReportService.ReportDetail> detail(@PathVariable("id") Long id) {
        return ApiResponse.ok(reportService.detail(id));
    }

    @GetMapping("/{id}/reading")
    public ApiResponse<ReportService.ReportReadingView> reading(@PathVariable("id") Long id) {
        return ApiResponse.ok(reportService.reading(id));
    }
}
