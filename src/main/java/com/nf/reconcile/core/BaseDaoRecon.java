package com.nf.reconcile.core;

public abstract class BaseDaoRecon {

    protected ReconciliationEngine engine;
    protected boolean fileOverride;
    protected boolean sendEmail;

    // Every DAO implements this method with the query(s) it wants to run
    protected abstract void execute() throws Exception;

    // Common entry point triggered by any DAO's main() method
    public static void run(BaseDaoRecon daoInstance) throws Exception {
        String propsPath        = System.getProperty("db.props", "src/main/resources/db.properties");
        String outputDir        = System.getProperty("output.dir", "./recon_reports");
        String policyFile       = System.getProperty("policy.file", "src/main/resources/policies.txt");
        boolean fetchFromOracle = Boolean.parseBoolean(System.getProperty("fetch.policies", "false"));
        boolean fileOverride    = Boolean.parseBoolean(System.getProperty("file.override", "false"));
        boolean sendEmail       = Boolean.parseBoolean(System.getProperty("send.email", "false"));

        ReconciliationEngine engine = new ReconciliationEngine(propsPath, outputDir, policyFile);

        // Prepare policies once (fetches from Oracle if fetch.policies=true, else reads policies.txt)
        engine.preparePolicies(
                "udrdalpha",
                "SELECT DISTINCT POLICY_NUMBER FROM ORACLE_SCHEMA.POLICY_MASTER WHERE ROWNUM <= 5000",
                fetchFromOracle
        );

        daoInstance.engine = engine;
        daoInstance.fileOverride = fileOverride;
        daoInstance.sendEmail = sendEmail;

        daoInstance.execute();
    }
}