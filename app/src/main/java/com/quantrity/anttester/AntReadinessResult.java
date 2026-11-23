package com.quantrity.anttester;

final class AntReadinessResult {
    final AntReadiness readiness;
    final int message;
    final DiagnosticAction action;

    AntReadinessResult(AntReadiness readiness, int message) {
        this(readiness, message, null);
    }

    AntReadinessResult(AntReadiness readiness, int message, DiagnosticAction action) {
        this.readiness = readiness;
        this.message = message;
        this.action = action;
    }
}
