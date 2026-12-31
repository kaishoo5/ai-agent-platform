package com.agent.aiagent.domain.usage;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

public record UsageBudgetPolicy(
        Boolean enabled, BigDecimal dailyLimitUsd, BigDecimal monthlyLimitUsd,
        Integer warningPercent, Integer criticalPercent, Boolean autoBlock, Boolean blockUnknown
) {
    public static UsageBudgetPolicy defaults() {
        return new UsageBudgetPolicy(false, null, null, 80, 90, true, true);
    }

    public void validate() {
        if (enabled == null || autoBlock == null || blockUnknown == null
                || warningPercent == null || criticalPercent == null
                || warningPercent < 1 || criticalPercent > 100 || warningPercent >= criticalPercent
                || !validLimit(dailyLimitUsd) || !validLimit(monthlyLimitUsd)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "비용 한도(0~1,000,000 USD, 소수 6자리) 및 1차/2차 경고 임계값(1~100%, 오름차순)을 확인해 주세요.");
        }
    }

    private static boolean validLimit(BigDecimal value) {
        return value == null || (value.signum() >= 0 && value.scale() <= 6
                && value.compareTo(new BigDecimal("1000000")) <= 0);
    }

    public boolean enforcing() {
        return Boolean.TRUE.equals(enabled) && (Boolean.TRUE.equals(autoBlock) || Boolean.TRUE.equals(blockUnknown));
    }
}
