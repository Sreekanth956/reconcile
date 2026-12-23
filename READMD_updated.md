# Database Data Reconciler (`db-data-reconciler`)

A high-performance, Java 21 reconciliation engine built to compare large datasets across SQL databases (such as **Oracle** to **Snowflake**) and generate color-coded, streaming Excel difference reports.

---

## Key Features

* **Parallel Query Execution:** Runs source and target queries concurrently using `CompletableFuture` with tuned JDBC fetch sizes (`5,000` rows/batch).
* **Streaming Excel Output (`SXSSFWorkbook`):** Writes tens of thousands of rows with minimal memory overhead.
* **Differences-Only Reporting:** Exact matches are counted in `Summary` and omitted from data sheets. If `0` differences exist, no empty data tabs are created.
* **Auto Sheet Splitting:** Automatically splits differences into `Sheet1`, `Sheet2`, `Sheet3`, etc., when rows exceed `45,000`.
* **Smart Normalization:** Automatically handles trailing decimal zeros (`100.00` vs `100` within `0.01` tolerance), midnight `DATE`/`TIMESTAMP` alignment, and string trimming.
* **Column Controls:**
  * **Excluded Columns:** Permanently ignored (e.g., `LAST_UPDATED_TS`, `ETL_BATCH_ID`).
  * **Blocked Columns:** Pending migration columns tracked in `Summary` without causing false-positive failures.
* **Two-Way Policy Input:** Fetch policy numbers dynamically via an Oracle discovery query (`fetch.policies=true`) or read directly from `policies.txt` (`fetch.policies=false`), auto-chunked into safe `IN (...)` batches of `999`.
* **Safe File Naming:** Overwrite existing reports (`file.override=true`) or auto-increment filenames (`Report_1.xlsx`, `Report_2.xlsx`) when `file.override=false`.
* **Optional Email Delivery:** Automatically emails the summary stats and attaches the generated `.xlsx` report when `send.email=true`.

---

## Project Structure

```text
db-data-reconciler/
├── pom.xml
├── .gitignore
├── README.md
├── keys/                                      <-- Git-ignored folder for .p8 private keys
├── recon_reports/                             <-- Git-ignored output folder for Excel files
└── src/main/
    ├── java/com/nf/reconcile/
    │   ├── core/
    │   │   ├── BaseDaoRecon.java              <-- Base runner extended by all DAO classes
    │   │   ├── DynamicConnectionManager.java  <-- Loads db.<alias>.* connections & .p8 keys
    │   │   ├── ReconRequest.java              <-- Query & column configuration model
    │   │   └── ReconciliationEngine.java      <-- Parallel fetcher, comparator & Excel writer
    │   ├── notify/
    │   │   └── ReconEmailSender.java          <-- SMTP email sender with Excel attachment
    │   └── dao/
    │       └── PolicyMasterDaoRecon.java      <-- DAO-specific queries & constants
    └── resources/
        ├── db.properties                      <-- Database & SMTP configuration
        └── policies.txt                       <-- Policy numbers list (1 per line)
```

---

## Quick Start (IntelliJ IDEA)

### 1. Configure Connections (`src/main/resources/db.properties`)
Fill in your source (`db.udrdalpha.*`) and target (`db.nfbeta.*`) credentials. Place your Snowflake `.p8` key inside the `keys/` folder.

```properties
###### SOURCE (ORACLE) ##############
db.udrdalpha.driver=oracle.jdbc.driver.OracleDriver
db.udrdalpha.url=jdbc:oracle:thin:@//hostname:1521/SERVICE_NAME
db.udrdalpha.username=YOUR_USER
db.udrdalpha.password=YOUR_PASSWORD
db.udrdalpha.databaseType=oracle

###### TARGET (SNOWFLAKE) ##############
db.nfbeta.driver=com.snowflake.client.jdbc.SnowflakeDriver
db.nfbeta.url=jdbc:snowflake://
db.nfbeta.username=YOUR_USER
db.nfbeta.encryptionKeyFile=keys/abc.p8
db.nfbeta.databaseType=snowflake
db.nfbeta.dbname=YOUR_DB
db.nfbeta.schemaname=PUBLIC
db.nfbeta.host=your_https://snowflakecomputing.com
db.nfbeta.port=443
db.nfbeta.accountname=your_account
db.nfbeta.warehousename=COMPUTE_WH

###### EMAIL (OPTIONAL) ##############
mail.smtp.host=https://company.com
mail.smtp.port=25
mail.from=recon-noreply@company.com
mail.recipients=qa-team@company.com, dev-lead@company.com
```

*(Tip: Run `git update-index --assume-unchanged src/main/resources/db.properties` locally so you never accidentally commit credentials.)*

### 2. Add Policy Numbers (`src/main/resources/policies.txt`)
Paste the policy numbers you want to compare (one per line), or run with `-Dfetch.policies=true` to populate this file automatically from Oracle.

### 3. Run Any DAO Class
1. Open any class in `src/main/java/com/nf/reconcile/dao/` (e.g., `PolicyMasterDaoRecon.java`).
2. Inside `execute()`, keep only the query method(s) you want to run uncommented.
3. Click the **green Play (`▶`) button** next to `main(...)` in IntelliJ.
4. Open the generated `.xlsx` file inside `./recon_reports/`.

---

## How to Add a New DAO Reconciliation Class

1. Create a new class in `src/main/java/com/nf/reconcile/dao/` extending `BaseDaoRecon`.
2. Define your DB aliases, primary keys (`POLICY_NUMBER` must be first), excluded/blocked columns, and SQL queries using `WHERE (:POLICY_LIST)` as `private static final` constants.
3. Implement `execute()` and add a `main` method calling `run(new YourDaoRecon())`.

```java
package com.nf.reconcile.dao;

import com.nf.reconcile.core.BaseDaoRecon;
import com.nf.reconcile.core.ReconRequest;
import java.util.List;
import java.util.Set;

public class PolicyClaimsDaoRecon extends BaseDaoRecon {

    private static final String SOURCE_DB = "udrdalpha";
    private static final String TARGET_DB = "nfbeta";

    private static final String CLAIMS_EXCEL_NAME = "PolicyClaims_Recon";
    private static final List<String> CLAIMS_PK_COLS = List.of("POLICY_NUMBER", "CLAIM_ID");
    private static final Set<String> CLAIMS_EXCLUDED_COLS = Set.of("LAST_UPDATED_TS");
    private static final Set<String> CLAIMS_BLOCKED_COLS = Set.of("ADJUSTER_NOTES");

    private static final String CLAIMS_ORACLE_SQL = """
            SELECT POLICY_NUMBER, CLAIM_ID, CLAIM_STATUS, CLAIM_AMOUNT, ADJUSTER_NOTES, LAST_UPDATED_TS
            FROM ORACLE_SCHEMA.POLICY_CLAIMS
            WHERE (:POLICY_LIST)
            """;

    private static final String CLAIMS_SNOWFLAKE_SQL = """
            SELECT POLICY_NUMBER, CLAIM_ID, CLAIM_STATUS, CLAIM_AMOUNT, NULL AS ADJUSTER_NOTES, LAST_UPDATED_TS
            FROM SNOWFLAKE_DB.PUBLIC.POLICY_CLAIMS
            WHERE (:POLICY_LIST)
            """;

    @Override
    protected void execute() throws Exception {
        engine.reconcile(new ReconRequest(
                SOURCE_DB, TARGET_DB, CLAIMS_EXCEL_NAME, fileOverride,
                CLAIMS_PK_COLS, CLAIMS_EXCLUDED_COLS, CLAIMS_BLOCKED_COLS,
                CLAIMS_ORACLE_SQL, CLAIMS_SNOWFLAKE_SQL, sendEmail
        ));
    }

    public static void main(String[] args) throws Exception {
        run(new PolicyClaimsDaoRecon());
    }
}
```

---

## VM Options Reference

Pass these flags in IntelliJ (**Edit Configurations → Add VM options**) or via CLI (`java -D...`):

| VM Option | Default | Description |
| :--- | :--- | :--- |
| `-Ddb.props` | `src/main/resources/db.properties` | Path to properties file |
| `-Dpolicy.file` | `src/main/resources/policies.txt` | Path to policy list text file |
| `-Doutput.dir` | `./recon_reports` | Folder where Excel files are saved |
| `-Dfetch.policies` | `false` | `true` = fetch policies from Oracle & save to `policies.txt`; `false` = read `policies.txt` |
| `-Dfile.override` | `false` | `true` = overwrite existing Excel file; `false` = create `_1.xlsx`, `_2.xlsx` |
| `-Dsend.email` | `false` | `true` = email summary & attach Excel report to `mail.recipients` |

### CLI Build & Run
```bash
mvn clean package
java -Dfetch.policies=false -Dfile.override=false -Dsend.email=true \
     -cp target/db-data-reconciler-1.0.0.jar com.nf.reconcile.dao.PolicyMasterDaoRecon
```