package com.agent.aiagent.domain.usage;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/usage/budget")
public class UsageBudgetController {
    private final UsageBudgetService service;

    @GetMapping
    public UsageBudgetService.Status status() {
        return service.status();
    }

    @PutMapping
    public UsageBudgetService.Status save(@RequestBody UsageBudgetPolicy policy) {
        return service.save(policy);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> invalid(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
    }
}
