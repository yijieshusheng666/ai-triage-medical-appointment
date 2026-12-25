package com.aitriage.web;

import com.aitriage.common.ApiResponse;
import com.aitriage.service.VisitorService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/visitors")
public class VisitorController {

    private final VisitorService visitorService;

    public VisitorController(VisitorService visitorService) {
        this.visitorService = visitorService;
    }

    /**
     * 文档表 6-2 仅列出绑定接口；预约选择就诊人需要读取列表，故补充本人就诊人列表只读接口。
     */
    @GetMapping
    public ApiResponse<List<VisitorService.VisitorView>> list() {
        return ApiResponse.ok(visitorService.listOwn());
    }

    @PostMapping
    public ApiResponse<VisitorService.VisitorView> bind(@RequestBody VisitorService.BindRequest request) {
        return ApiResponse.ok(visitorService.bind(request));
    }
}
