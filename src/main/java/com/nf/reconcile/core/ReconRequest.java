package com.nf.reconcile.core;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public record ReconRequest(
        String sourceDbAlias,
        String targetDbAlias,
        String excelFileName,
        boolean fileOverride,
        List<String> primaryKeyCols,
        Set<String> excludedCols,
        Set<String> blockedCols,
        String sourceSqlTemplate,
        String targetSqlTemplate,
        boolean sendEmail,
        List<String> emailRecipients
) {
    public ReconRequest {
        if (primaryKeyCols == null || primaryKeyCols.isEmpty()) {
            throw new IllegalArgumentException("At least one primary key column must be provided");
        }
        primaryKeyCols = primaryKeyCols.stream().map(String::toUpperCase).toList();
        excludedCols = normalize(excludedCols);
        blockedCols = normalize(blockedCols);
        emailRecipients = emailRecipients == null ? List.of() : List.copyOf(emailRecipients);
    }

    public ReconRequest(
            String sourceDbAlias, String targetDbAlias, String excelFileName, boolean fileOverride,
            List<String> primaryKeyCols, Set<String> excludedCols, Set<String> blockedCols,
            String sourceSqlTemplate, String targetSqlTemplate, boolean sendEmail
    ) {
        this(sourceDbAlias, targetDbAlias, excelFileName, fileOverride,
                primaryKeyCols, excludedCols, blockedCols,
                sourceSqlTemplate, targetSqlTemplate, sendEmail, List.of());
    }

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