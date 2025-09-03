package com.mongolid.bankprocessor.service;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import java.io.File;
import java.io.FileInputStream;
import java.util.*;

@Service
public class ExcelParserService {

    private final DataFormatter dataFormatter = new DataFormatter();

    /**
     * Parse rows into a list of maps keyed by header name (or column index if header missing)
     * headerRowIndex is 0-based index of the header row; pass -1 to use column indices as keys.
     */
    public List<Map<String, Object>> parseFile(File file, int sheetIndex, int headerRowIndex) throws Exception {
        try (FileInputStream fis = new FileInputStream(file);
             Workbook wb = new XSSFWorkbook(fis)) {
            Sheet sheet = wb.getSheetAt(sheetIndex);
            Map<Integer, String> headerMap = new HashMap<>();

            if (headerRowIndex >= 0) {
                Row headerRow = sheet.getRow(headerRowIndex);
                if (headerRow != null) {
                    for (Cell c : headerRow) {
                        String header = dataFormatter.formatCellValue(c).trim();
                        headerMap.put(c.getColumnIndex(), header);
                    }
                }
            }
            if (!headerMap.isEmpty()) {
                System.out.println("Header map for file {} sheet {}: {}");
                System.out.println(file.getName());
                System.out.println(sheetIndex);
                System.out.println(headerMap);
            } else {
                System.out.println("No header map (using numeric keys) for file {} sheet {}. First row keys will be numeric indices.");
                System.out.println(file.getName());
                System.out.println(sheetIndex);
            }

            List<Map<String, Object>> rows = new ArrayList<>();
            int startRow = (headerRowIndex >= 0) ? headerRowIndex + 1 : sheet.getFirstRowNum();
            for (int r = startRow; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                Map<String, Object> rowMap = new HashMap<>();
                boolean allEmpty = true;

                // note: getLastCellNum() returns (lastIndex+1) or -1 if no cells
                int lastCellNum = row.getLastCellNum();
                if (lastCellNum <= 0) {
                    // nothing in this row
                    continue;
                }

                for (int ci = 0; ci < lastCellNum; ci++) {
                    Cell cell = row.getCell(ci);
                    String key = headerMap.containsKey(ci) ? headerMap.get(ci) : String.valueOf(ci);
                    Object val = null;
                    if (cell != null) {
                        // Determine the effective cell type. If it's a formula, inspect the cached result type.
                        CellType cellType = cell.getCellType();
                        if (cellType == CellType.FORMULA) {
                            cellType = cell.getCachedFormulaResultType();
                        }

                        // Only call numeric/date getters when the effective type is NUMERIC.
                        if (cellType == CellType.NUMERIC) {
                            if (DateUtil.isCellDateFormatted(cell)) {
                                // safe: cell is numeric and formatted as date
                                val = cell.getDateCellValue();
                            } else {
                                val = cell.getNumericCellValue();
                            }
                        } else if (cellType == CellType.BOOLEAN) {
                            val = cell.getBooleanCellValue();
                        } else {
                            // STRING, BLANK, or other types -> get as formatted string
                            String txt = dataFormatter.formatCellValue(cell).trim();
                            val = txt;
                        }

                        if (val != null && !(val instanceof String && ((String) val).isEmpty())) {
                            allEmpty = false;
                        }
                    }
                    rowMap.put(key, val);
                }
                if (!allEmpty) {
                    rows.add(rowMap);
                }
            }
            return rows;
        }
    }
}
