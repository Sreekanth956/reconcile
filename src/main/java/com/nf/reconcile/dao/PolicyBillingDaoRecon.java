package com.nf.reconcile.dao;

import com.nf.reconcile.core.ReconRequest;
import com.nf.reconcile.core.ReconciliationEngine;

import java.util.List;
import java.util.Set;

public class PolicyBillingDaoRecon {

    private final ReconciliationEngine engine;
    private final boolean fileOverride;
    private final boolean sendEmail;
    private final List<String> recipients;

    public PolicyBillingDaoRecon(ReconciliationEngine engine, boolean fileOverride, boolean sendEmail, List<String> recipients) {
        this.engine = engine;
        this.fileOverride = fileOverride;
        this.sendEmail = sendEmail;
        this.recipients = recipients;
    }

    public void runBillingSummaryRecon() throws Exception {
        String oracleSql = """
                SELECT POLICY_NUMBER, BILLING_PLAN, TOTAL_PAID, BALANCE_DUE
                FROM ORACLE_SCHEMA.POLICY_BILLING
                WHERE (:POLICY_LIST)
                """;

        String snowflakeSql = """
                SELECT POLICY_NUMBER, BILLING_PLAN, TOTAL_PAID, BALANCE_DUE
                FROM SNOWFLAKE_DB.PUBLIC.POLICY_BILLING
                WHERE (:POLICY_LIST)
                """;

        ReconRequest request = new ReconRequest(
                "udrdalpha",
                "nfbeta",
                "PolicyBilling_Summary_Recon",
                fileOverride,
                List.of("POLICY_NUMBER"),
                Set.of(),
                Set.of(),
                oracleSql,
                snowflakeSql,
                sendEmail,
                recipients
        );

        engine.reconcile(request);
    }

    public static void main(String[] args) throws Exception {
        String propsPath  = System.getProperty("db.props", "src/main/resources/db.properties");
        String outputDir  = System.getProperty("output.dir", "./recon_reports");
        String policyFile = System.getProperty("policy.file", "src/main/resources/policies.txt");
        boolean fetchFromOracle = Boolean.parseBoolean(System.getProperty("fetch.policies", "false"));
        boolean fileOverride    = Boolean.parseBoolean(System.getProperty("file.override", "false"));
        boolean sendEmail       = Boolean.parseBoolean(System.getProperty("send.email", "false"));

        ReconciliationEngine engine = new ReconciliationEngine(propsPath, outputDir, policyFile);
        engine.preparePolicies(
                "udrdalpha",
                "SELECT DISTINCT POLICY_NUMBER FROM ORACLE_SCHEMA.POLICY_MASTER WHERE ROWNUM <= 5000",
                fetchFromOracle
        );

        PolicyBillingDaoRecon daoRecon = new PolicyBillingDaoRecon(
                engine,
                fileOverride,
                sendEmail,
                List.of("qa-team@company.com")
        );

        daoRecon.runBillingSummaryRecon();
    }
}
