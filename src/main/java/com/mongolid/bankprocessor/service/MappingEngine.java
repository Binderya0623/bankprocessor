package com.mongolid.bankprocessor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongolid.bankprocessor.model.StatementDetail;
import com.mongolid.bankprocessor.model.StatementHdr;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.*;
import java.util.Date;
import java.util.Map;

@Service
public class MappingEngine {

    private final ObjectMapper objectMapper = new ObjectMapper();

    public StatementHdr mapToStatement(Map<String, Object> row, JsonNode mapping, String sourceBank, String sourceFile) {
        if (mapping == null || mapping.isMissingNode()) return null;
        JsonNode stmtMap = mapping.get("statement");
        if (stmtMap == null || stmtMap.isNull()) return null;

        StatementHdr s = new StatementHdr();
        s.setSourceBank(sourceBank);
        s.setSourceFile(sourceFile);
        s.setRawPayload(toJson(row));

        s.setStatementId(getString(row, stmtMap, "STATEMENT_ID"));
        s.setRequestId(getString(row, stmtMap, "REQUEST_ID"));
        s.setBankCode(getString(row, stmtMap, "BANK_CODE"));
        s.setAccountNo(getString(row, stmtMap, "ACCOUNT_NO"));
        s.setAccountName(getString(row, stmtMap, "ACCOUNT_NAME"));
        s.setMainFlag(getString(row, stmtMap, "MAIN_FLAG"));
        s.setTxnCount(getInt(row, stmtMap, "TXN_COUNT"));
        s.setIncome(getDecimal(row, stmtMap, "INCOME"));
        s.setOutcome(getDecimal(row, stmtMap, "OUTCOME"));
        s.setStartDate(getDateTime(row, stmtMap, "START_DATE"));
        s.setEndDate(getDateTime(row, stmtMap, "END_DATE"));
        s.setCreatedDate(getDateTime(row, stmtMap, "CREATED_DATE"));
        s.setStatementDate(getDateTime(row, stmtMap, "STATEMENT_DATE"));

        return s;
    }

    public StatementDetail mapToDetail(Map<String, Object> row, JsonNode mapping, String sourceBank) {
        if (mapping == null || mapping.isMissingNode()) return null;
        JsonNode dmap = mapping.get("detail");
        if (dmap == null || dmap.isNull()) return null;

        StatementDetail d = new StatementDetail();
        d.setSourceBank(sourceBank);
        d.setRawPayload(toJson(row));

        d.setDetailId(getString(row, dmap, "DETAIL_ID"));
        d.setStatementId(getString(row, dmap, "STATEMENT_ID"));
        d.setTxnType(getString(row, dmap, "TXN_TYPE"));
        d.setTxnDesc(getString(row, dmap, "TXN_DESC"));
        d.setCoAccount(getString(row, dmap, "CO_ACCOUNT"));
        d.setUseFlag(getString(row, dmap, "USE_FLAG"));
        d.setUseFlagUserId(getString(row, dmap, "USE_FLAG_USER_ID"));
        d.setStatus(getString(row, dmap, "STATUS"));

        d.setTxnDate(getDateTime(row, dmap, "TXN_DATE"));
        d.setUseFlagDate(getDateTime(row, dmap, "USE_FLAG_DATE"));

        d.setPreBalance(getDecimal(row, dmap, "PRE_BALANCE"));
        d.setPostBalance(getDecimal(row, dmap, "POST_BALANCE"));
        d.setTxnAmount(pickTxnAmount(row, dmap));


        return d;
    }

    /* ---------- helpers ---------- */

    private String toJson(Map<String, Object> row) {
        try {
            return objectMapper.writeValueAsString(row);
        } catch (Exception e) {
            return "{}";
        }
    }

    // safe getter for the mapping node for a given field
    private JsonNode nodeFor(JsonNode mapRoot, String field) {
        if (mapRoot == null || mapRoot.isMissingNode()) return null;
        JsonNode node = mapRoot.get(field);
        if (node == null || node.isNull()) return null;
        return node;
    }

    private String keyNameFromNode(JsonNode node) {
        if (node == null) return null;
        if (node.hasNonNull("colName")) return node.get("colName").asText(null);
        if (node.hasNonNull("colIndex")) return node.get("colIndex").asText(null);
        return null;
    }

    private String getString(Map<String, Object> row, JsonNode mapRoot, String field) {
        try {
            JsonNode node = mapRoot.get(field);
            if (node == null) return null;

            // 1) Try configured colName
            if (node.has("colName")) {
                String colName = node.get("colName").asText();
                if (colName != null) {
                    Object v = row.get(colName);
                    if (v != null) return normalizeValue(v);
                }
            }

            // 2) Try configured colIndex (string or numeric)
            if (node.has("colIndex")) {
                String idxText = node.get("colIndex").asText();
                // row keys from parser are strings like "0","1",... so try that
                Object v = row.get(idxText);
                if (v != null) return normalizeValue(v);
                // try numeric key form
                try {
                    int idx = Integer.parseInt(idxText);
                    v = row.get(String.valueOf(idx));
                    if (v != null) return normalizeValue(v);
                } catch (NumberFormatException ignored) {}
            }

            // 3) Try the canonical field name itself (maybe the parser uses those)
            Object v = row.get(field);
            if (v != null) return normalizeValue(v);

            // 4) Case-insensitive header match fallback
            String lowerField = field.toLowerCase();
            for (String key : row.keySet()) {
                if (key == null) continue;
                if (key.toLowerCase().contains(lowerField) || lowerField.contains(key.toLowerCase())) {
                    Object val = row.get(key);
                    if (val != null) return normalizeValue(val);
                }
            }
        } catch (Exception e) {
            System.out.println("getString failed for field {}: {}");
            System.out.println(field);
            System.out.println( e.getMessage());
        }
        return null;
    }

    private BigDecimal pickTxnAmount(Map<String,Object> row, JsonNode detailMap) {
        // try mapping for TXN_AMOUNT
        BigDecimal direct = getDecimal(row, detailMap, "TXN_AMOUNT");
        if (direct != null) return direct;

        // fallback: try separate DEBIT / CREDIT fields if mapped
        BigDecimal debit = getDecimal(row, detailMap, "DEBIT");
        BigDecimal credit = getDecimal(row, detailMap, "CREDIT");

        if (debit != null && debit.compareTo(BigDecimal.ZERO) != 0) {
            // treat debit as negative, change if you want positive
            return debit.negate();
        }
        if (credit != null) {
            return credit;
        }
        // last fallback: try column indices 3 and 4 by raw row keys
        Object dRaw = row.get("3");
        Object cRaw = row.get("4");
        if (dRaw instanceof Number) return BigDecimal.valueOf(((Number)dRaw).doubleValue()).negate();
        if (cRaw instanceof Number) return BigDecimal.valueOf(((Number)cRaw).doubleValue());
        if (dRaw != null) {
            try { return new BigDecimal(dRaw.toString()).negate(); } catch(Exception e) {}
        }
        if (cRaw != null) {
            try { return new BigDecimal(cRaw.toString()); } catch(Exception e) {}
        }
        return null;
    }

    private String normalizeValue(Object v) {
        if (v == null) return null;
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (d == Math.floor(d)) return String.valueOf((long) d);
            return String.valueOf(d);
        } else if (v instanceof Date) {
            return java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME
                    .format(((Date) v).toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime());
        } else {
            return String.valueOf(v).trim();
        }
    }

    private String stripNonAlphaNumeric(String s) {
        return s == null ? "" : s.replaceAll("[^A-Za-z0-9А-Яа-яёЁ\\u0080-\\uFFFF]", "");
    }

    private Integer getInt(Map<String, Object> row, JsonNode mapRoot, String field) {
        String s = getString(row, mapRoot, field);
        if (s == null) return null;
        try {
            if (s.contains(".")) s = s.substring(0, s.indexOf('.'));
            return Integer.valueOf(s);
        } catch (Exception e) {
            try {
                // maybe numeric object in row
                JsonNode node = nodeFor(mapRoot, field);
                String key = keyNameFromNode(node);
                Object v = key == null ? null : row.get(key);
                if (v instanceof Number) {
                    return ((Number) v).intValue();
                }
            } catch (Exception ex) {}
            return null;
        }
    }

    private BigDecimal getDecimal(Map<String, Object> row, JsonNode mapRoot, String field) {
        String s = getString(row, mapRoot, field);
        if (s != null) {
            try {
                s = s.replace(",", "");
                return new BigDecimal(s);
            } catch (Exception e) {
                // fall through to try numeric object
            }
        }
        try {
            JsonNode node = nodeFor(mapRoot, field);
            String key = keyNameFromNode(node);
            Object v = key == null ? null : row.get(key);
            if (v instanceof Number) {
                return BigDecimal.valueOf(((Number) v).doubleValue());
            } else if (v instanceof String) {
                String t = ((String) v).replace(",", "");
                return new BigDecimal(t);
            }
        } catch (Exception ex) {}
        return null;
    }

    private LocalDateTime getDateTime(Map<String, Object> row, JsonNode mapRoot, String field) {
        try {
            JsonNode node = nodeFor(mapRoot, field);
            if (node == null) return null;
            String key = keyNameFromNode(node);
            if (key == null) return null;
            Object v = row.get(key);
            if (v == null) return null;

            if (v instanceof Date) {
                return LocalDateTime.ofInstant(((Date) v).toInstant(), ZoneId.systemDefault());
            } else if (v instanceof Number) {
                double d = ((Number) v).doubleValue();
                long epochMillis = (long) ((d - 25569d) * 86400d * 1000d); // excel serial -> epoch
                return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault());
            } else {
                String s = String.valueOf(v).trim();
                if (s.isEmpty()) return null;
                // try ISO first, then common patterns
                try {
                    return LocalDateTime.parse(s);
                } catch (Exception e1) {
                    try {
                        return LocalDate.parse(s).atStartOfDay();
                    } catch (Exception e2) {
                        try {
                            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
                            return LocalDateTime.parse(s, fmt);
                        } catch (Exception e3) {
                            // last resort: try yyyy-MM-dd
                            try {
                                java.time.format.DateTimeFormatter f2 = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd");
                                return LocalDate.parse(s, f2).atStartOfDay();
                            } catch (Exception ignore) { }
                        }
                    }
                }
            }
        } catch (Exception e) {
            // swallow and return null to avoid bubbling NPE
        }
        return null;
    }
}