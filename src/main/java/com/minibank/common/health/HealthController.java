package com.minibank.common.health;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** GET /health 요청을 받아 상태에 맞는 HTTP 코드로 응답한다. */
@RestController
public class HealthController {

    private final HealthService healthService;

    public HealthController(HealthService healthService) {
        this.healthService = healthService;
    }

    @GetMapping("/health")
    public ResponseEntity<HealthResponse> health() {
        HealthResponse response = healthService.check();
        HttpStatus httpStatus = response.status() == HealthStatus.UP
                ? HttpStatus.OK                    // 200
                : HttpStatus.SERVICE_UNAVAILABLE;  // 503
        return ResponseEntity.status(httpStatus).body(response);
    }
}
