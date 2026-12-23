package com.nf.reconcile.core;

public abstract class BaseDaoRecon {

    protected ReconciliationEngine engine;
    protected boolean fileOverride;
    protected boolean sendEmail;

    protected abstract void execute() throws Exception;

    public static void run(BaseDaoRecon daoInstance) throws Exception {
        String propsPath        = System.getProperty("db.props", "src/main/resources/db.properties");
        String outputDir        = System.getProperty("output.dir", "./recon_reports");
        String policyFile       = System.getProperty("policy.file", "src/main/resources/policies.txt");
        boolean fetchFromOracle = Boolean.parseBoolean(System.getProperty("fetch.policies", "false"));
        boolean fileOverride    = Boolean.parseBoolean(System.getProperty("file.override", "false"));
        boolean sendEmail       = Boolean.parseBoolean(System.getProperty("send.email", "false"));

        ReconciliationEngine engine = new ReconciliationEngine(propsPath, outputDir, policyFile);

        String discoveryDb  = engine.getConfig("policy.discovery.db", "udrdalpha");
        String discoverySql = engine.getConfig("policy.discovery.sql", "");

        engine.preparePolicies(discoveryDb, discoverySql, fetchFromOracle);

        daoInstance.engine = engine;
        daoInstance.fileOverride = fileOverride;
        daoInstance.sendEmail = sendEmail;

        daoInstance.execute();
    }
}