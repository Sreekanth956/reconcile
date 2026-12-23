package com.nf.reconcile.core;

import com.nf.reconcile.notify.ReconEmailSender;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.FileOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

public class ReconciliationEngine {

    // ================= FEATURE FLAGS (TOGGLE / UNCOMMENT FOR FUTURE NEEDS) =================
    private static final boolean ENABLE_PREFLIGHT_CHECK   = true;  // Validates SQL syntax in <1s before data pull
    private static final boolean ENABLE_COLUMN_BREAKDOWN  = true;  // Prints per-column mismatch counts on Summary
    private static final boolean ENABLE_EXCEL_AUTO_FILTER = true;  // Adds Excel filter dropdowns on Sheet1, Sheet2...
    // =======================================================================================

    private static final String POLICY_COL = "POLICY_NUMBER";
    private static final int JDBC_FETCH_SIZE = 5000;
    private static final int IN_CLAUSE_CHUNK_SIZE = 999;
    private static final int MAX_ROWS_PER_DIFF_SHEET = 45_000;
    private static final BigDecimal NUMERIC_TOLERANCE = new BigDecimal("0.01");

    private final DynamicConnectionManager connManager;
    private final Path outputDir;
    private final Path policyFile;

    public ReconciliationEngine(String dbPropsPath, String outputDirPath, String policyFilePath) {
        this.connManager = new DynamicConnectionManager(dbPropsPath);
        this.outputDir = Path.of(outputDirPath);
        this.policyFile = Path.of(policyFilePath);
    }

    /**
     * Refresh policies.txt from an Oracle query when fetchFromOracle = true,
     * or verify policies.txt exists when fetchFromOracle = false.
     */
    public void preparePolicies(String oracleDbAlias, String discoverySql, boolean fetchFromOracle) throws Exception {
        if (!fetchFromOracle) {
            if (!Files.exists(policyFile)) {
                throw new IllegalStateException("Policy file not found: " + policyFile.toAbsolutePath());
            }
            return;
        }
        List<String> policies = new ArrayList<>();
        try (Connection conn = connManager.getConnection(oracleDbAlias);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(discoverySql)) {
            stmt.setFetchSize(JDBC_FETCH_SIZE);
            while (rs.next()) {
                String val = rs.getString(1);
                if (val != null && !val.isBlank()) policies.add(val.trim());
            }
        }
        if (policyFile.getParent() != null) Files.createDirectories(policyFile.getParent());
        Files.write(policyFile, policies, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        System.out.println("Fetched & saved " + policies.size() + " policies to " + policyFile);
    }

    /**
     * Core common method called by every DAO class
     */
    public Path reconcile(ReconRequest req) throws Exception {
        long start = System.currentTimeMillis();
        Files.createDirectories(outputDir);

        List<String> policies = readPoliciesFromFile();
        if (policies.isEmpty()) {
            throw new IllegalStateException("No policy numbers found in: " + policyFile);
        }

        if (ENABLE_PREFLIGHT_CHECK) {
            validateQuerySchema(req);
        }

        String finalSourceSql = injectPolicyInClause(req.sourceSqlTemplate(), POLICY_COL, policies);
        String finalTargetSql = injectPolicyInClause(req.targetSqlTemplate(), POLICY_COL, policies);

        Path outputExcel = resolveOutputFilePath(outputDir, req.excelFileName(), req.fileOverride());
        System.out.printf("Starting Recon [%s] (%s vs %s) for %d policies...%n",
                req.excelFileName(), req.sourceDbAlias(), req.targetDbAlias(), policies.size());

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<QueryResult> srcFuture = CompletableFuture.supplyAsync(
                    () -> fetchData(req.sourceDbAlias(), finalSourceSql, req.primaryKeyCols()), executor);
            CompletableFuture<QueryResult> tgtFuture = CompletableFuture.supplyAsync(
                    () -> fetchData(req.targetDbAlias(), finalTargetSql, req.primaryKeyCols()), executor);

            QueryResult srcData = srcFuture.join();
            QueryResult tgtData = tgtFuture.join();

            ReconStats stats = generateExcel(req, srcData, tgtData, outputExcel);
            double elapsedSec = (System.currentTimeMillis() - start) / 1000.0;

            System.out.printf("Completed [%s] in %.2fs | Status: %s | File: %s%n%n",
                    req.excelFileName(), elapsedSec, stats.status(), outputExcel.toAbsolutePath());

            if (req.sendEmail()) {
                List<String> recipients = !req.emailRecipients().isEmpty()
                        ? req.emailRecipients()
                        : Arrays.stream(connManager.getProperties().getProperty("mail.recipients", "").split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .toList();

                String subject = String.format("[%s] Reconciliation Report: %s", stats.status(), req.excelFileName());
                String body = String.format("""
                        Reconciliation completed for %s (%s vs %s).

                        Status: %s
                        Source Total Rows: %d
                        Target Total Rows: %d
                        Matched Rows: %d
                        Value Mismatches: %d
                        Extra in %s: %d
                        Extra in %s: %d
                        Duration: %.2f seconds
                        """,
                        req.excelFileName(), req.sourceDbAlias(), req.targetDbAlias(),
                        stats.status(), stats.srcTotal(), stats.tgtTotal(), stats.matched(),
                        stats.mismatched(), req.sourceDbAlias(), stats.srcExtra(),
                        req.targetDbAlias(), stats.tgtExtra(), elapsedSec);

                ReconEmailSender.sendReconReport(
                        connManager.getProperties(), recipients, subject, body, outputExcel);
            }

            return outputExcel;
        } finally {
            executor.shutdown();
        }
    }

    private void validateQuerySchema(ReconRequest req) {
        String testSrcSql = "SELECT * FROM (" + req.sourceSqlTemplate().replace(":POLICY_LIST", "1=0") + ") WHERE 1=0";
        String testTgtSql = "SELECT * FROM (" + req.targetSqlTemplate().replace(":POLICY_LIST", "1=0") + ") WHERE 1=0";

        try (Connection sConn = connManager.getConnection(req.sourceDbAlias());
             Statement sStmt = sConn.createStatement();
             ResultSet sRs = sStmt.executeQuery(testSrcSql);
             Connection tConn = connManager.getConnection(req.targetDbAlias());
             Statement tStmt = tConn.createStatement();
             ResultSet tRs = tStmt.executeQuery(testTgtSql)) {
            // Schema & syntax valid
        } catch (SQLException e) {
            throw new RuntimeException("Pre-flight SQL validation failed for [" + req.excelFileName() + "]: " + e.getMessage(), e);
        }
    }

    private List<String> readPoliciesFromFile() throws Exception {
        return Files.readAllLines(policyFile, StandardCharsets.UTF_8).stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .distinct()
                .toList();
    }

    private static String injectPolicyInClause(String sqlTemplate, String colName, List<String> policies) {
        if (!sqlTemplate.contains(":POLICY_LIST")) return sqlTemplate;
        List<String> chunks = new ArrayList<>();
        for (int i = 0; i < policies.size(); i += IN_CLAUSE_CHUNK_SIZE) {
            List<String> sub = policies.subList(i, Math.min(i + IN_CLAUSE_CHUNK_SIZE, policies.size()));
            String inVals = sub.stream()
                    .map(p -> "'" + p.replace("'", "''") + "'")
                    .collect(Collectors.joining(","));
            chunks.add(colName + " IN (" + inVals + ")");
        }
        return sqlTemplate.replace(":POLICY_LIST", String.join(" OR ", chunks));
    }

    private static Path resolveOutputFilePath(Path dir, String baseName, boolean fileOverride) {
        String cleanName = baseName.endsWith(".xlsx") ? baseName.substring(0, baseName.length() - 5) : baseName;
        Path candidate = dir.resolve(cleanName + ".xlsx");
        if (fileOverride || !Files.exists(candidate)) return candidate;
        int counter = 1;
        while (true) {
            Path next = dir.resolve(cleanName + "_" + counter + ".xlsx");
            if (!Files.exists(next)) return next;
            counter++;
        }
    }

    private record CompositeKey(List<String> keyValues) {}
    private record QueryResult(List<String> columns, Map<CompositeKey, List<Object[]>> rowsByKey, long totalRowCount) {}
    private record ReconStats(String status, long srcTotal, long tgtTotal, long matched, long mismatched, long srcExtra, long tgtExtra) {}

    private QueryResult fetchData(String dbAlias, String sql, List<String> pkCols) {
        Map<CompositeKey, List<Object[]>> groupedRows = new LinkedHashMap<>(16384);
        List<String> columns = new ArrayList<>();
        long totalRows = 0;

        try (Connection conn = connManager.getConnection(dbAlias);
             Statement stmt = conn.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {

            stmt.setFetchSize(JDBC_FETCH_SIZE);
            try (ResultSet rs = stmt.executeQuery(sql)) {
                ResultSetMetaData meta = rs.getMetaData();
                int colCount = meta.getColumnCount();
                Map<String, Integer> colIndexMap = new HashMap<>();

                for (int i = 1; i <= colCount; i++) {
                    String label = meta.getColumnLabel(i).toUpperCase(Locale.ROOT);
                    columns.add(label);
                    colIndexMap.put(label, i - 1);
                }

                int[] pkIndices = new int[pkCols.size()];
                for (int i = 0; i < pkCols.size(); i++) {
                    Integer idx = colIndexMap.get(pkCols.get(i));
                    if (idx == null) throw new IllegalArgumentException(dbAlias + " query missing PK: " + pkCols.get(i));
                    pkIndices[i] = idx;
                }

                while (rs.next()) {
                    totalRows++;
                    Object[] row = new Object[colCount];
                    for (int i = 0; i < colCount; i++) {
                        row[i] = normalizeValue(rs.getObject(i + 1));
                    }
                    List<String> keyVals = new ArrayList<>(pkIndices.length);
                    for (int idx : pkIndices) keyVals.add(String.valueOf(row[idx]));
                    groupedRows.computeIfAbsent(new CompositeKey(keyVals), k -> new ArrayList<>(1)).add(row);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error executing query on DB [" + dbAlias + "]", e);
        }
        return new QueryResult(columns, groupedRows, totalRows);
    }

    private static Object normalizeValue(Object val) {
        if (val == null) return "";
        if (val instanceof BigDecimal bd) return bd.stripTrailingZeros();
        if (val instanceof Timestamp ts) {
            LocalDateTime ldt = ts.toLocalDateTime().withNano(0);
            return (ldt.getHour() == 0 && ldt.getMinute() == 0 && ldt.getSecond() == 0) ? ldt.toLocalDate() : ldt;
        }
        if (val instanceof java.sql.Date dt) return dt.toLocalDate();
        return val.toString().trim();
    }

    private static boolean areValuesEqual(Object o1, Object o2) {
        if (Objects.equals(o1, o2)) return true;
        if (o1 instanceof BigDecimal b1 && o2 instanceof BigDecimal b2) {
            return b1.subtract(b2).abs().compareTo(NUMERIC_TOLERANCE) <= 0;
        }
        if (o1 instanceof LocalDate d1 && o2 instanceof LocalDateTime dt2) return d1.equals(dt2.toLocalDate());
        if (o1 instanceof LocalDateTime dt1 && o2 instanceof LocalDate d2) return dt1.toLocalDate().equals(d2);
        return String.valueOf(o1).equals(String.valueOf(o2));
    }

    private static class LazyDiffSheetWriter {
        private final SXSSFWorkbook workbook;
        private final ReconRequest req;
        private final List<String> compareCols;
        private final CellStyle headerStyle;
        private SXSSFSheet currentSheet;
        private int sheetIndex = 1;
        private int currentRowNum = 0;

        LazyDiffSheetWriter(SXSSFWorkbook workbook, ReconRequest req, List<String> compareCols, CellStyle headerStyle) {
            this.workbook = workbook;
            this.req = req;
            this.compareCols = compareCols;
            this.headerStyle = headerStyle;
            // Lazy creation: Sheet1 is only created when the first mismatch/extra occurs
        }

        private void createNextSheet() {
            this.currentSheet = workbook.createSheet("Sheet" + sheetIndex);
            this.currentRowNum = 0;
            Row header = currentSheet.createRow(currentRowNum++);
            int c = 0;
            for (String pkCol : req.primaryKeyCols()) createCell(header, c++, pkCol, headerStyle);
            createCell(header, c++, "DIFF_STATUS", headerStyle);
            for (String col : compareCols) {
                createCell(header, c++, col + " (" + req.sourceDbAlias() + ")", headerStyle);
                createCell(header, c++, col + " (" + req.targetDbAlias() + ")", headerStyle);
            }
            if (ENABLE_EXCEL_AUTO_FILTER) {
                currentSheet.setAutoFilter(new CellRangeAddress(0, 0, 0, c - 1));
            }
            sheetIndex++;
        }

        Row nextRow() {
            if (currentSheet == null || currentRowNum > MAX_ROWS_PER_DIFF_SHEET) {
                createNextSheet();
            }
            return currentSheet.createRow(currentRowNum++);
        }

        int getSheetsCreated() {
            return sheetIndex - 1;
        }
    }

    private ReconStats generateExcel(ReconRequest req, QueryResult src, QueryResult tgt, Path outputPath) throws Exception {
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(100)) {
            workbook.setCompressTempFiles(true);

            CellStyle headerStyle = createCellStyle(workbook, IndexedColors.DARK_BLUE, IndexedColors.WHITE, true);
            CellStyle srcDiffStyle = createCellStyle(workbook, IndexedColors.ROSE, IndexedColors.BLACK, false);
            CellStyle tgtDiffStyle = createCellStyle(workbook, IndexedColors.LIGHT_YELLOW, IndexedColors.BLACK, false);
            CellStyle missingStyle = createCellStyle(workbook, IndexedColors.GREY_25_PERCENT, IndexedColors.BLACK, false);

            SXSSFSheet summarySheet = workbook.createSheet("Summary");

            Set<String> pkSet = new HashSet<>(req.primaryKeyCols());
            List<String> compareCols = src.columns().stream()
                    .filter(col -> !pkSet.contains(col) && !req.excludedCols().contains(col) && !req.blockedCols().contains(col))
                    .toList();

            Map<String, Integer> srcColIdx = buildColIndexMap(src.columns());
            Map<String, Integer> tgtColIdx = buildColIndexMap(tgt.columns());
            Map<String, Long> columnMismatchCounts = new LinkedHashMap<>();
            for (String col : compareCols) columnMismatchCounts.put(col, 0L);

            LazyDiffSheetWriter diffWriter = new LazyDiffSheetWriter(workbook, req, compareCols, headerStyle);

            long matched = 0, mismatched = 0, srcExtra = 0, tgtExtra = 0;
            Set<CompositeKey> allKeys = new LinkedHashSet<>(src.rowsByKey().keySet());
            allKeys.addAll(tgt.rowsByKey().keySet());

            for (CompositeKey key : allKeys) {
                List<Object[]> unmatchedSrc = new ArrayList<>(src.rowsByKey().getOrDefault(key, List.of()));
                List<Object[]> unmatchedTgt = new ArrayList<>(tgt.rowsByKey().getOrDefault(key, List.of()));

                Iterator<Object[]> sIter = unmatchedSrc.iterator();
                while (sIter.hasNext()) {
                    Object[] sRow = sIter.next();
                    Iterator<Object[]> tIter = unmatchedTgt.iterator();
                    while (tIter.hasNext()) {
                        if (isExactMatch(sRow, tIter.next(), compareCols, srcColIdx, tgtColIdx)) {
                            matched++;
                            sIter.remove();
                            tIter.remove();
                            break;
                        }
                    }
                }

                int pairCount = Math.min(unmatchedSrc.size(), unmatchedTgt.size());
                for (int i = 0; i < pairCount; i++) {
                    mismatched++;
                    writeMismatchRow(diffWriter.nextRow(), key, unmatchedSrc.get(i), unmatchedTgt.get(i),
                            compareCols, srcColIdx, tgtColIdx, srcDiffStyle, tgtDiffStyle, columnMismatchCounts);
                }
                for (int i = pairCount; i < unmatchedSrc.size(); i++) {
                    srcExtra++;
                    writeExtraRow(diffWriter.nextRow(), key, "EXTRA_IN_" + req.sourceDbAlias().toUpperCase(),
                            unmatchedSrc.get(i), null, compareCols, srcColIdx, tgtColIdx, missingStyle);
                }
                for (int i = pairCount; i < unmatchedTgt.size(); i++) {
                    tgtExtra++;
                    writeExtraRow(diffWriter.nextRow(), key, "EXTRA_IN_" + req.targetDbAlias().toUpperCase(),
                            null, unmatchedTgt.get(i), compareCols, srcColIdx, tgtColIdx, missingStyle);
                }
            }

            writeSummary(summarySheet, headerStyle, req, src.totalRowCount(), tgt.totalRowCount(),
                    matched, mismatched, srcExtra, tgtExtra, diffWriter.getSheetsCreated(), columnMismatchCounts);

            try (FileOutputStream out = new FileOutputStream(outputPath.toFile())) {
                workbook.write(out);
            }
            workbook.dispose();

            String status = (mismatched == 0 && srcExtra == 0 && tgtExtra == 0) ? "PASS" : "FAIL";
            return new ReconStats(status, src.totalRowCount(), tgt.totalRowCount(), matched, mismatched, srcExtra, tgtExtra);
        }
    }

    private static boolean isExactMatch(Object[] sRow, Object[] tRow, List<String> cols,
                                        Map<String, Integer> sIdx, Map<String, Integer> tIdx) {
        for (String col : cols) {
            Object v1 = sRow[sIdx.get(col)];
            Integer idx2 = tIdx.get(col);
            Object v2 = (idx2 != null) ? tRow[idx2] : "COL_MISSING";
            if (!areValuesEqual(v1, v2)) return false;
        }
        return true;
    }

    private static void writeMismatchRow(Row row, CompositeKey key, Object[] sRow, Object[] tRow,
                                         List<String> cols, Map<String, Integer> sIdx,
                                         Map<String, Integer> tIdx, CellStyle sStyle, CellStyle tStyle,
                                         Map<String, Long> columnMismatchCounts) {
        int c = 0;
        for (String pkVal : key.keyValues()) createCell(row, c++, pkVal, null);
        createCell(row, c++, "VALUE_MISMATCH", null);

        for (String col : cols) {
            Object v1 = sRow[sIdx.get(col)];
            Integer idx2 = tIdx.get(col);
            Object v2 = (idx2 != null) ? tRow[idx2] : "COL_MISSING";
            boolean diff = !areValuesEqual(v1, v2);
            if (diff) {
                columnMismatchCounts.merge(col, 1L, Long::sum);
            }
            createCell(row, c++, String.valueOf(v1), diff ? sStyle : null);
            createCell(row, c++, String.valueOf(v2), diff ? tStyle : null);
        }
    }

    private static void writeExtraRow(Row row, CompositeKey key, String status,
                                      Object[] sRow, Object[] tRow, List<String> cols,
                                      Map<String, Integer> sIdx, Map<String, Integer> tIdx, CellStyle style) {
        int c = 0;
        for (String pkVal : key.keyValues()) createCell(row, c++, pkVal, style);
        createCell(row, c++, status, style);

        for (String col : cols) {
            String v1 = (sRow != null) ? String.valueOf(sRow[sIdx.get(col)]) : "";
            Integer idx2 = tIdx.get(col);
            String v2 = (tRow != null && idx2 != null) ? String.valueOf(tRow[idx2]) : "";
            createCell(row, c++, v1, style);
            createCell(row, c++, v2, style);
        }
    }

    private static void writeSummary(SXSSFSheet sheet, CellStyle headerStyle, ReconRequest req,
                                     long srcTotal, long tgtTotal, long matched,
                                     long mismatched, long srcExtra, long tgtExtra,
                                     int diffSheets, Map<String, Long> columnMismatchCounts) {
        Object[][] rows = {
                {"Metric", "Value"},
                {"Report Name", req.excelFileName()},
                {"Source DB -> Target DB", req.sourceDbAlias() + " -> " + req.targetDbAlias()},
                {"Executed By", System.getProperty("user.name")},
                {"Timestamp", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))},
                {"Primary Key Columns", String.join(", ", req.primaryKeyCols())},
                {"Excluded Columns", req.excludedCols().isEmpty() ? "None" : String.join(", ", req.excludedCols())},
                {"Blocked Columns (Pending)", req.blockedCols().isEmpty() ? "None" : String.join(", ", req.blockedCols())},
                {req.sourceDbAlias() + " Total Rows", srcTotal},
                {req.targetDbAlias() + " Total Rows", tgtTotal},
                {"Matched Rows", matched},
                {"Value Mismatch Rows", mismatched},
                {"Extra in " + req.sourceDbAlias(), srcExtra},
                {"Extra in " + req.targetDbAlias(), tgtExtra},
                {"Difference Sheets Created", diffSheets}
        };

        int r = 0;
        for (; r < rows.length; r++) {
            Row row = sheet.createRow(r);
            CellStyle style = (r == 0) ? headerStyle : null;
            createCell(row, 0, String.valueOf(rows[r][0]), style);
            Cell val = row.createCell(1);
            if (r == 0) {
                val.setCellValue(String.valueOf(rows[r][1]));
                val.setCellStyle(headerStyle);
            } else if (rows[r][1] instanceof Number num) {
                val.setCellValue(num.longValue());
            } else {
                val.setCellValue(String.valueOf(rows[r][1]));
            }
        }

        if (ENABLE_COLUMN_BREAKDOWN && !columnMismatchCounts.isEmpty()) {
            r += 2;
            Row breakdownHeader = sheet.createRow(r++);
            createCell(breakdownHeader, 0, "Column Name", headerStyle);
            createCell(breakdownHeader, 1, "Mismatch Count", headerStyle);

            for (Map.Entry<String, Long> entry : columnMismatchCounts.entrySet()) {
                Row row = sheet.createRow(r++);
                createCell(row, 0, entry.getKey(), null);
                row.createCell(1).setCellValue(entry.getValue());
            }
        }

        sheet.setColumnWidth(0, 12500);
        sheet.setColumnWidth(1, 9000);
    }

    private static Map<String, Integer> buildColIndexMap(List<String> cols) {
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < cols.size(); i++) map.put(cols.get(i), i);
        return map;
    }

    private static CellStyle createCellStyle(Workbook wb, IndexedColors bg, IndexedColors fg, boolean bold) {
        CellStyle style = wb.createCellStyle();
        style.setFillForegroundColor(bg.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        Font font = wb.createFont();
        font.setColor(fg.getIndex());
        font.setBold(bold);
        style.setFont(font);
        return style;
    }

    private static void createCell(Row row, int colIndex, String value, CellStyle style) {
        Cell cell = row.createCell(colIndex);
        cell.setCellValue(value != null ? value : "");
        if (style != null) cell.setCellStyle(style);
    }
}
