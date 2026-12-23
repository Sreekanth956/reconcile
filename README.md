# Oracle to Snowflake Policy Reconciler

High-performance Java 21 reconciliation utility designed for comparing Oracle (`udrdalpha`) and Snowflake (`nfbeta`) datasets across thousands of policies.

## Features
- **DAO-Centric Modular Design**: Each DAO has its own runner class (`PolicyMasterDaoRecon_org`, `PolicyBillingDaoRecon`, etc.) while delegating heavy execution to `ReconciliationEngine`.
- **Two-Way Policy Resolution**: Fetch policy numbers dynamically via an Oracle query into `policies.txt` (`fetch.policies=true`) or read directly from `policies.txt` (`fetch.policies=false`).
- **Auto-Batched SQL `IN` Clauses**: Safely expands `(:POLICY_LIST)` into chunks of 999 items to avoid Oracle `ORA-01795`.
- **Smart Column Controls**: Supports `primaryKeyCols` (always starting with `POLICY_NUMBER`), `excludedCols` (ignored timestamps/audit columns), and `blockedCols` (pending Snowflake migration columns).
- **Streaming Multi-Sheet Excel Output**:
  - `Summary` sheet with row counts, match metrics, and audit metadata.
  - Lazy diff sheets (`Sheet1`, `Sheet2`, ...) created **only if mismatches exist**, auto-splitting at 45,000 rows with side-by-side color highlighting.
- **File Override Control**: Overwrite existing reports (`file.override=true`) or auto-increment (`_1`, `_2`, `file.override=false`).
- **Optional Email Notification**: Sends summary metrics and attaches the generated `.xlsx` report via `ReconEmailSender`.

## Setup
1. Update `src/main/resources/db.properties` with your Oracle and Snowflake connection details.
2. Place your Snowflake `.p8` private key inside `keys/abc.p8` (git-ignored).
3. Add policy numbers to `src/main/resources/policies.txt` (or set `-Dfetch.policies=true`).

## Running via Maven / CLI
```bash
mvn clean package

java -Ddb.props=src/main/resources/db.properties \
     -Dpolicy.file=src/main/resources/policies.txt \
     -Doutput.dir=./recon_reports \
     -Dfetch.policies=false \
     -Dfile.override=false \
     -Dsend.email=false \
     -cp target/oracle-snowflake-reconciler-1.0.0.jar \
     com.nf.reconcile.dao.PolicyMasterDaoRecon_org
```
