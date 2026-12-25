package com.aitriage.web;

import com.aitriage.common.ApiResponse;
import com.aitriage.service.TriageService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/triage/sessions")
public class TriageController {

    private final TriageService triageService;

    public TriageController(TriageService triageService) {
        this.triageService = triageService;
    }

    @PostMapping
    public ApiResponse<TriageService.TriageTurnResponse> create(
            @RequestBody TriageService.CreateRequest request) {
        return ApiResponse.ok(triageService.create(request));
    }

    @PostMapping("/{id}/answer")
    public ApiResponse<TriageService.TriageTurnResponse> answer(
            @PathVariable("id") Long id,
            @RequestBody TriageService.AnswerRequest request) {
        return ApiResponse.ok(triageService.answer(id, request));
    }

    @GetMapping("/{id}/result")
    public ApiResponse<TriageService.TriageResultView> result(@PathVariable("id") Long id) {
        return ApiResponse.ok(triageService.result(id));
    }
}
