package com.example.data.model

enum class CommissionRateType {
    NONE,
    PERCENT,
    FIXED
}

enum class TestLevel {
    NORMAL,
    LEVEL_2
}

enum class TestDepartment {
    USG,
    PATHOLOGY,
    XRAY
}

enum class DepartmentFilter {
    ALL,
    USG,
    PATHOLOGY,
    XRAY
}

enum class Gender {
    MALE,
    FEMALE,
    OTHER
}

enum class PaymentMethod {
    CASH,
    UPI,
    BANK,
    CHEQUE
}

enum class PaymentSource {
    MANUAL,
    AUTO,
    REVERSAL_UNDO
}

enum class CommissionSource {
    AUTO,
    MANUAL
}

enum class CommissionRuleSource {
    SELF_ZERO,
    MANUAL_LINE,
    MANUAL_OVERRIDE,
    DOCTOR_TEST_RATE,
    DOCTOR_DEFAULT,
    TEST_LEVEL,
    GLOBAL_DEFAULT
}

enum class AuditAction {
    ENTRY_DELETE,
    ENTRY_EDIT,
    MONTH_LOCK,
    MONTH_UNLOCK,
    PRICE_CHANGE,
    RATE_CHANGE,
    MANUAL_COMMISSION,
    PAYMENT_ADDED,
    PAYMENT_REVERSAL,
    REVERSAL_UNDO,
    SERIAL_RENUMBER,
    BACKUP_RESTORE,
    DUPLICATE_CLEANUP,
    ENTRY_MERGE,
    DUPLICATE_ENTRY_MERGE,
    LEDGER_FIX,
    AUTO_NORMALIZE,
    PAYMENT_DELETE,
    ENTRY_RESTORE,
    PRICE_ADJUST
}
