package com.nf.reconcile.dao;

import com.nf.reconcile.core.ReconRequest;
import com.nf.reconcile.core.ReconciliationEngine;

import java.util.List;
import java.util.Set;

public class PolicyMasterDaoRecon {

    // ================= DB ALIASES =================
    private static final String SOURCE_DB = "udrdalpha";
    private static final String TARGET_DB = "nfbeta";

    // ================= QUERY 1 CONSTANTS =================
    private static final String HEADER_EXCEL_NAME = "PolicyMaster_Header_Recon";
    private static final List<String> HEADER_PK_COLS = List.of("POLICY_NUMBER");
    private static final Set<String> HEADER_EXCLUDED_COLS = Set.of("LAST_UPDATED_TS");
    private static final Set<String> HEADER_BLOCKED_COLS = Set.of("AGENT_COMMISSION_AMT");

    private static final String HEADER_ORACLE_SQL = """
            SELECT POLICY_NUMBER, CUSTOMER_NAME, PREMIUM_AMOUNT, STATUS,
                   AGENT_COMMISSION_AMT, LAST_UPDATED_TS
            FROM ORACLE_SCHEMA.POLICY_MASTER
            WHERE (:POLICY_LIST)
            """;

    private static final String HEADER_SNOWFLAKE_SQL = """
            SELECT POLICY_NUMBER, CUSTOMER_NAME, PREMIUM_AMOUNT, STATUS,
                   NULL AS AGENT_COMMISSION_AMT, LAST_UPDATED_TS
            FROM SNOWFLAKE_DB.PUBLIC.POLICY_MASTER
            WHERE (:POLICY_LIST)
            """;

    // ================= QUERY 2 CONSTANTS =================
    private static final String ADDRESS_EXCEL_NAME = "PolicyMaster_Address_Recon";
    private static final List<String> ADDRESS_PK_COLS = List.of("POLICY_NUMBER", "ADDRESS_TYPE");

    private static final String ADDRESS_ORACLE_SQL = """
            SELECT POLICY_NUMBER, ADDRESS_TYPE, CITY, STATE, ZIP_CODE
            FROM ORACLE_SCHEMA.POLICY_ADDRESS
            WHERE (:POLICY_LIST)
            """;

    private static final String ADDRESS_SNOWFLAKE_SQL = """
            SELECT POLICY_NUMBER, ADDRESS_TYPE, CITY, STATE, ZIP_CODE
            FROM SNOWFLAKE_DB.PUBLIC.POLICY_ADDRESS
            WHERE (:POLICY_LIST)
            """;

    // ================= INSTANCE FIELDS & METHODS =================
    private final ReconciliationEngine engine;
    private final boolean fileOverride;
    private final boolean sendEmail;

    public PolicyMasterDaoRecon(ReconciliationEngine engine, boolean fileOverride, boolean sendEmail) {
        this.engine = engine;
        this.fileOverride = fileOverride;
        this.sendEmail = sendEmail;
    }

    public void runPolicyHeaderRecon() throws Exception {
        ReconRequest request = new ReconRequest(
                SOURCE_DB,
                TARGET_DB,
                HEADER_EXCEL_NAME,
                fileOverride,
                HEADER_PK_COLS,
                HEADER_EXCLUDED_COLS,
                HEADER_BLOCKED_COLS,
                HEADER_ORACLE_SQL,
                HEADER_SNOWFLAKE_SQL,
                sendEmail
        );
        engine.reconcile(request);
    }

    public void runPolicyAddressRecon() throws Exception {
        ReconRequest request = new ReconRequest(
                SOURCE_DB,
                TARGET_DB,
                ADDRESS_EXCEL_NAME,
                fileOverride,
                ADDRESS_PK_COLS,
                ADDRESS_ORACLE_SQL,
                ADDRESS_SNOWFLAKE_SQL,
                sendEmail
        );
        engine.reconcile(request);
    }
}