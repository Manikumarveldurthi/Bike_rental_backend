package com.business.bikerental.common;

import com.business.bikerental.common.response.ApiResponse;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public liveness endpoint used by the frontend to verify connectivity. */
@RestController
@RequestMapping("/api/v1")
public class PingController {
    @GetMapping("/ping")
    public ApiResponse<Map<String, String>> ping() {
        return ApiResponse.ok(Map.of("service", "bikerental", "status", "UP"));
    }
}
