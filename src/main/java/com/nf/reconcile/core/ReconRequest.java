package com.nf.reconcile.core;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public record ReconRequest(
        String sourceDbAlias,          // e.g., "udrdalpha"
        String targetDbAlias,          // e.g., "nfbeta"
        String excelFileName,          // e.g., "PolicyMaster_Header_Recon" (without .xlsx)
        boolean fileOverride,          // true = overwrite, false = _1, _2, _3
        List<String> primaryKeyCols,   // Must start with "POLICY_NUMBER"
        Set<String> excludedCols,      // Permanently ignored columns
        Set<String> blockedCols,       // Pending Snowflake migration columns
        String sourceSqlTemplate,      // Contains (:POLICY_LIST) placeholder
        String targetSqlTemplate,      // Contains (:POLICY_LIST) placeholder
        boolean sendEmail,             // Toggle email notification
        List<String> emailRecipients   // Optional: falls back to mail.recipients in db.properties
) {
    public ReconRequest {
        primaryKeyCols = primaryKeyCols.stream().map(String::toUpperCase).toList();
        if (primaryKeyCols.isEmpty() || !primaryKeyCols.get(0).equals("POLICY_NUMBER")) {
            throw new IllegalArgumentException("First PK column must be POLICY_NUMBER");
        }
        excludedCols = normalize(excludedCols);
        blockedCols = normalize(blockedCols);
        emailRecipients = emailRecipients == null ? List.of() : List.copyOf(emailRecipients);
    }

    // Convenience constructor 1: Uses mail.recipients from db.properties automatically
    public ReconRequest(
            String sourceDbAlias, String targetDbAlias, String excelFileName, boolean fileOverride,
            List<String> primaryKeyCols, Set<String> excludedCols, Set<String> blockedCols,
            String sourceSqlTemplate, String targetSqlTemplate, boolean sendEmail
    ) {
        this(sourceDbAlias, targetDbAlias, excelFileName, fileOverride,
                primaryKeyCols, excludedCols, blockedCols,
                sourceSqlTemplate, targetSqlTemplate, sendEmail, List.of());
    }

    // Convenience constructor 2: No excluded/blocked columns AND uses mail.recipients from db.properties
    public ReconRequest(
            String sourceDbAlias, String targetDbAlias, String excelFileName, boolean fileOverride,
            List<String> primaryKeyCols, String sourceSqlTemplate, String targetSqlTemplate, boolean sendEmail
    ) {
        this(sourceDbAlias, targetDbAlias, excelFileName, fileOverride,
                primaryKeyCols, Set.of(), Set.of(),
                sourceSqlTemplate, targetSqlTemplate, sendEmail, List.of());
    }

    private static Set<String> normalize(Set<String> input) {
        return input == null ? Set.of() : input.stream()
                .map(String::toUpperCase)
                .collect(Collectors.toUnmodifiableSet());
    }
}
