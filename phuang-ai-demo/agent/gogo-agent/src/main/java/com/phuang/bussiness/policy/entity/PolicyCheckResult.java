package com.phuang.bussiness.policy.entity;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class PolicyCheckResult {

    private boolean compliant;

    private List<String> violations = new ArrayList<>();

    private List<String> suggestions = new ArrayList<>();

    public static PolicyCheckResult compliant() {
        PolicyCheckResult result = new PolicyCheckResult();
        result.setCompliant(true);
        return result;
    }
}
