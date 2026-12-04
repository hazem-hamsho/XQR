package com.secureqr.core;

public enum QrPayloadKind {
    MESSAGE, ENROLLMENT, UNSUPPORTED;
    public static QrPayloadKind classify(String code) {
        if (PqcQr.isCandidate(code)) return MESSAGE;
        if (OrganizationEnrollment.isCandidate(code)) return ENROLLMENT;
        return UNSUPPORTED;
    }
}
