package com.agent.aiagent.domain.usage;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/usage")
public class UsageController {
    private final UsageDashboardService dashboard;
    private final UsagePricingService pricing;

    @GetMapping("/dashboard")
    public UsageDashboardService.Dashboard dashboard(
            @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) String provider, @RequestParam(required = false) String model,
            @RequestParam(required = false) String purpose, @RequestParam(required = false) String requestId,
            @RequestParam(defaultValue = "0") int page) {
        return dashboard.dashboard(from, to, provider, model, purpose, requestId, page);
    }

    @GetMapping("/prices")
    public List<UsagePricingService.Price> prices() {
        return pricing.list();
    }

    @PutMapping("/prices")
    public UsagePricingService.Price savePrice(@RequestBody UsagePricingService.Price request) {
        return pricing.save(request);
    }

    @DeleteMapping("/prices/{model}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePrice(@PathVariable String model) {
        pricing.delete(model);
    }

    public record FxRate(BigDecimal rate) {}

    @PutMapping("/fx")
    public FxRate saveFx(@RequestBody FxRate rate) {
        return new FxRate(pricing.saveFx(rate.rate()));
    }
}
