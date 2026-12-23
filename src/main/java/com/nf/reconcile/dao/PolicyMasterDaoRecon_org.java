package com.nf.reconcile.dao;

import com.nf.reconcile.core.ReconRequest;
import com.nf.reconcile.core.ReconciliationEngine;

import java.util.List;
import java.util.Set;

public class PolicyMasterDaoRecon_org {

    private final ReconciliationEngine engine;
    private final boolean fileOverride;
    private final boolean sendEmail;
    private final List<String> recipients;

    public PolicyMasterDaoRecon_org(ReconciliationEngine engine, boolean fileOverride, boolean sendEmail, List<String> recipients) {
        this.engine = engine;
        this.fileOverride = fileOverride;
        this.sendEmail = sendEmail;
        this.recipients = recipients;
    }

    // Query 1 in PolicyMasterDao
    public void runPolicyHeaderRecon() throws Exception {
        String oracleSql = """
                SELECT POLICY_NUMBER, CUSTOMER_NAME, PREMIUM_AMOUNT, STATUS,
                       AGENT_COMMISSION_AMT, LAST_UPDATED_TS
                FROM ORACLE_SCHEMA.POLICY_MASTER
                WHERE (:POLICY_LIST)
                """;

        String snowflakeSql = """
                SELECT POLICY_NUMBER, CUSTOMER_NAME, PREMIUM_AMOUNT, STATUS,
                       NULL AS AGENT_COMMISSION_AMT, LAST_UPDATED_TS
                FROM SNOWFLAKE_DB.PUBLIC.POLICY_MASTER
                WHERE (:POLICY_LIST)
                """;

        ReconRequest request = new ReconRequest(
                "udrdalpha",
                "nfbeta",
                "PolicyMaster_Header_Recon",
                fileOverride,
                List.of("POLICY_NUMBER"),
                Set.of("LAST_UPDATED_TS"),
                Set.of("AGENT_COMMISSION_AMT"),
                oracleSql,
                snowflakeSql,
                sendEmail,
                recipients
        );

        engine.reconcile(request);
    }

    // Query 2 in PolicyMasterDao
    public void runPolicyAddressRecon() throws Exception {
        String oracleSql = """
                SELECT POLICY_NUMBER, ADDRESS_TYPE, CITY, STATE, ZIP_CODE
                FROM ORACLE_SCHEMA.POLICY_ADDRESS
                WHERE (:POLICY_LIST)
                """;

        String snowflakeSql = """
                SELECT POLICY_NUMBER, ADDRESS_TYPE, CITY, STATE, ZIP_CODE
                FROM SNOWFLAKE_DB.PUBLIC.POLICY_ADDRESS
                WHERE (:POLICY_LIST)
                """;

        ReconRequest request = new ReconRequest(
                "udrdalpha",
                "nfbeta",
                "PolicyMaster_Address_Recon",
                fileOverride,
                List.of("POLICY_NUMBER", "ADDRESS_TYPE"),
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

        PolicyMasterDaoRecon_org daoRecon = new PolicyMasterDaoRecon_org(
                engine,
                fileOverride,
                sendEmail,
                List.of("qa-team@company.com", "dev-lead@company.com")
        );

        // Run a single query from this DAO:
        daoRecon.runPolicyHeaderRecon();

        // Uncomment to run additional queries in this DAO:
        // daoRecon.runPolicyAddressRecon();
    }
}
