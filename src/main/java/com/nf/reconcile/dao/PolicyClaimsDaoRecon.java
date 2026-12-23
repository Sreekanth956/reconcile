package com.nf.reconcile.dao;

import com.nf.reconcile.core.BaseDaoRecon;
import com.nf.reconcile.core.ReconRequest;

import java.util.List;
import java.util.Set;

public class PolicyClaimsDaoRecon extends BaseDaoRecon {

    private static final String SOURCE_DB = "udrdalpha";
    private static final String TARGET_DB = "nfbeta";

    // ==================== QUERY 1 CONSTANTS ====================
    private static final String CLAIMS_EXCEL_NAME = "PolicyClaims_Header_Recon";
    private static final List<String> CLAIMS_PK_COLS = List.of("POLICY_NUMBER", "CLAIM_ID");
    private static final Set<String> CLAIMS_EXCLUDED_COLS = Set.of("LAST_UPDATED_TS");
    private static final Set<String> CLAIMS_BLOCKED_COLS = Set.of("ADJUSTER_NOTES");

    private static final String CLAIMS_ORACLE_SQL = """
            SELECT POLICY_NUMBER, CLAIM_ID, CLAIM_STATUS, CLAIM_AMOUNT,
                   ADJUSTER_NOTES, LAST_UPDATED_TS
            FROM ORACLE_SCHEMA.POLICY_CLAIMS
            WHERE (:POLICY_LIST)
            """;

    private static final String CLAIMS_SNOWFLAKE_SQL = """
            SELECT POLICY_NUMBER, CLAIM_ID, CLAIM_STATUS, CLAIM_AMOUNT,
                   NULL AS ADJUSTER_NOTES, LAST_UPDATED_TS
            FROM SNOWFLAKE_DB.PUBLIC.POLICY_CLAIMS
            WHERE (:POLICY_LIST)
            """;

    // ==================== QUERY 2 CONSTANTS ====================
    private static final String PAYMENTS_EXCEL_NAME = "PolicyClaims_Payments_Recon";
    private static final List<String> PAYMENTS_PK_COLS = List.of("POLICY_NUMBER", "PAYMENT_ID");

    private static final String PAYMENTS_ORACLE_SQL = """
            SELECT POLICY_NUMBER, PAYMENT_ID, PAID_AMOUNT, PAYMENT_DATE
            FROM ORACLE_SCHEMA.CLAIM_PAYMENTS
            WHERE (:POLICY_LIST)
            """;

    private static final String PAYMENTS_SNOWFLAKE_SQL = """
            SELECT POLICY_NUMBER, PAYMENT_ID, PAID_AMOUNT, PAYMENT_DATE
            FROM SNOWFLAKE_DB.PUBLIC.CLAIM_PAYMENTS
            WHERE (:POLICY_LIST)
            """;

    // ==================== EXECUTION LOGIC ====================
    @Override
    protected void execute() throws Exception {
        runClaimsHeaderRecon();
        // Uncomment when you want to run Query 2 as well:
        // runClaimsPaymentsRecon();
    }

    public void runClaimsHeaderRecon() throws Exception {
        engine.reconcile(new ReconRequest(
                SOURCE_DB, TARGET_DB, CLAIMS_EXCEL_NAME, fileOverride,
                CLAIMS_PK_COLS, CLAIMS_EXCLUDED_COLS, CLAIMS_BLOCKED_COLS,
                CLAIMS_ORACLE_SQL, CLAIMS_SNOWFLAKE_SQL, sendEmail
        ));
    }

    public void runClaimsPaymentsRecon() throws Exception {
        engine.reconcile(new ReconRequest(
                SOURCE_DB, TARGET_DB, PAYMENTS_EXCEL_NAME, fileOverride,
                PAYMENTS_PK_COLS,
                PAYMENTS_ORACLE_SQL, PAYMENTS_SNOWFLAKE_SQL, sendEmail
        ));
    }

    // Click the green Run button here in IntelliJ to generate this DAO's Excel report
    public static void main(String[] args) throws Exception {
        run(new PolicyClaimsDaoRecon());
    }
}