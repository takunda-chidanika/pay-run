package com.payrun.api.check;

public record CheckResult(boolean passed, String reason) {

    static final CheckResult PASSED = new CheckResult(true, null);

    static CheckResult rejected(String reason) {
        return new CheckResult(false, reason);
    }
}
