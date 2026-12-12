package io.github.daniyalek.bank;

record Loan(long principal, int months, int annualRate) {
    double monthlyPayment() {
        if (annualRate == 0) {
            return (double) principal / months;
        }
        double monthlyRate = annualRate / 1200.0;
        return principal * monthlyRate / -Math.expm1(-months * Math.log1p(monthlyRate));
    }

    long totalPayment() {
        return Math.round(monthlyPayment() * months);
    }
}
