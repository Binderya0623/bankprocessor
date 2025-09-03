package com.mongolid.bankprocessor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongolid.bankprocessor.model.StatementDetail;
import com.mongolid.bankprocessor.model.StatementHdr;
import com.mongolid.bankprocessor.repo.StatementDetailRepository;
import com.mongolid.bankprocessor.repo.StatementHdrRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.io.File;
import java.util.*;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class ImportService {
    public static int detailsSkipped = 0;
    public static int detailsInserted = 0;
    private final ExcelParserService parser;
    private final MappingEngine mapper;
    private final StatementHdrRepository hdrRepo;
    private final StatementDetailRepository detailRepo;
    private final ObjectMapper objectMapper;

    @Value("${import.mappings-path:classpath:mappings}")
    private String mappingsPath;

    public ImportService(ExcelParserService parser, MappingEngine mapper,
                         StatementHdrRepository hdrRepo, StatementDetailRepository detailRepo,
                         ObjectMapper objectMapper) {
        this.parser = parser;
        this.mapper = mapper;
        this.hdrRepo = hdrRepo;
        this.detailRepo = detailRepo;
        this.objectMapper = objectMapper;
    }

    /**
     * Process one file with a given mapping JsonNode
     */
    @Transactional
    public void processFile(File file, JsonNode mapping) throws Exception {
        if (mapping == null || mapping.isMissingNode()) {
            System.out.println("No mapping provided for file: " + file.getName());
            return;
        }

        JsonNode mappingRoot = mapping.path("mapping"); // safe: MissingNode if absent
        String sourceBank = mapping.path("bankCode").asText("UNKNOWN");
        int sheet = mapping.path("sheet").asInt(0);
        int headerRowIndex = mapping.path("headerRowIndex").asInt(-1);

        List<Map<String, Object>> rows = parser.parseFile(file, sheet, headerRowIndex);
        if (rows == null || rows.isEmpty()) {
            System.out.println("No rows parsed from file: " + file.getName());
            return;
        }

        // Precompute statement id mapping node if present (may be missing)
        JsonNode stmtIdNode = mappingRoot.path("statement").path("STATEMENT_ID");
        String stmtIdColName = null;
        if (!stmtIdNode.isMissingNode() && stmtIdNode.hasNonNull("colName")) {
            stmtIdColName = stmtIdNode.get("colName").asText();
        } else if (!stmtIdNode.isMissingNode() && stmtIdNode.hasNonNull("colIndex")) {
            stmtIdColName = stmtIdNode.get("colIndex").asText();
        }

        for (Map<String, Object> row : rows) {
            // determine whether row looks like a statement row by checking the configured statement id column
            Object stmtVal = null;
            if (stmtIdColName != null) {
                stmtVal = row.get(stmtIdColName);
            }

            boolean hasStmtId = stmtVal != null && !String.valueOf(stmtVal).trim().isEmpty();

            if (hasStmtId) {
                StatementHdr s = mapper.mapToStatement(row, mappingRoot, sourceBank, file.getName());
                if (s == null) {
                    // mapping did not produce a statement for this row — skip or log
                    System.out.println("Mapping produced null StatementHdr for row; skipping. File=" + file.getName());
                    continue;
                }

                // support idempotence: if exists skip or update
                Optional<StatementHdr> existing = (s.getStatementId() != null) ?
                        hdrRepo.findByStatementIdAndSourceBank(s.getStatementId(), sourceBank) : Optional.empty();

                if (existing.isPresent()) {
                    StatementHdr ex = existing.get();
                    // update only non-null fields (optional behavior)
                    ex.setRawPayload(s.getRawPayload());
                    ex.setAccountName(s.getAccountName());
                    ex.setAccountNo(s.getAccountNo());
                    ex.setStartDate(s.getStartDate());
                    ex.setEndDate(s.getEndDate());
                    hdrRepo.save(ex);
                } else {
                    hdrRepo.save(s);
                }
            } else {
                // treat as detail
                StatementDetail d = mapper.mapToDetail(row, mappingRoot, sourceBank);
                if (d == null) {
                    System.out.println("Mapping produced null StatementDetail for row; skipping. File=" + file.getName());
                    continue;
                }

                // only try to link if statement id is present on the detail
                if (d.getStatementId() != null) {
                    Optional<StatementHdr> parent = hdrRepo.findByStatementIdAndSourceBank(d.getStatementId(), sourceBank);
                    parent.ifPresent(d::setStatementRef);
                }
                System.out.println("Saving detail bindy: statementId={}, detailId={}, sourceBank={}");
                System.out.println(d.getStatementId());
                System.out.println(d.getDetailId());
                System.out.println(d.getSourceBank());
//                System.out.println(d.);
//                inside ImportService.processFile loop, before calling mapper
                System.out.println("Row keys: {}");
                System.out.println(row.keySet());
                System.out.println("Row sample values: {}");
                System.out.println(row.entrySet().stream().limit(10).toList());
                System.out.println("Mapping statement keys: {}");
                System.out.println(mapping.path("mapping").path("statement").toString());
                System.out.println("Mapping detail keys: {}");
                System.out.println(mapping.path("mapping").path("detail").toString());

                if (d.getDetailId() == null || d.getDetailId().isEmpty()) {
                    d.setDetailId(UUID.randomUUID().toString());
                }
                if (d.getStatementId() == null || d.getStatementId().isEmpty()) {
                    // optional: infer from the file name or set to statementRef's statementId if available
                    d.setStatementId("UNKNOWN-" + file.getName());
                }
                // mnii nemsen heseg
                if (d.getSourceBank() == null || d.getSourceBank().isBlank()) {
                    // mappingJson should have a bankCode; but ensure we use provided 'sourceBank' param value too
                    d.setSourceBank(sourceBank != null && !sourceBank.isBlank() ? sourceBank :
                            (mapping.path("bankCode").asText("UNKNOWN")));
                }

// fallback detailId and statementId safety
                if (d.getDetailId() == null || d.getDetailId().isBlank()) {
                    d.setDetailId(java.util.UUID.randomUUID().toString());
                }
                if (d.getStatementId() == null || d.getStatementId().isBlank()) {
                    d.setStatementId("UNKNOWN-" + file.getName());
                }

// Final guard: if still null then skip and log error
                if (d.getSourceBank() == null || d.getSourceBank().isBlank()) {
                    detailsSkipped++;
                    continue;
                }

                detailRepo.save(d);
                detailsInserted++;
                detailRepo.save(d);
            }
        }
    }

    /**
     * Load mapping JSONs from resources/mappings directory.
     * Works both in IDE and when packaged as jar (uses getInputStream()).
     */
    public List<JsonNode> loadMappings() throws Exception {
        List<JsonNode> list = new ArrayList<>();
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:mappings/*.json");
        for (Resource r : resources) {
            String s;
            // Use InputStream to support reading inside JARs
            try (InputStream in = r.getInputStream()) {
                s = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (s != null && !s.isEmpty()) {
                list.add(objectMapper.readTree(s));
            }
        }
        return list;
    }

    // input avahiin tuld
    @Transactional
    public Map<String,Integer> processFileWithStats(File file, JsonNode mapping) throws Exception {
        int statementsInserted = 0;
        int statementsUpdated = 0;
        int detailsInserted = 0;
        int detailsSkipped = 0;

        String sourceBank = mapping.path("bankCode").asText("UNKNOWN");
        int sheet = mapping.path("sheet").asInt(0);
        int headerRowIndex = mapping.path("headerRowIndex").asInt(-1);

        List<Map<String, Object>> rows = parser.parseFile(file, sheet, headerRowIndex);

        JsonNode mappingRoot = mapping.path("mapping");

        for (Map<String, Object> row : rows) {
            // Determine statement vs detail as before: by presence of mapped STATEMENT_ID in statement mapping
            JsonNode stmtIdNode = mappingRoot.path("statement").path("STATEMENT_ID");
            String stmtKey = null;
            if (stmtIdNode != null && (stmtIdNode.has("colName") || stmtIdNode.has("colIndex"))) {
                stmtKey = stmtIdNode.has("colName") ? stmtIdNode.get("colName").asText() :
                        (stmtIdNode.has("colIndex") ? stmtIdNode.get("colIndex").asText() : null);
            }

            Object stmtVal = (stmtKey != null) ? row.get(stmtKey) : null;

            if (stmtVal != null && !String.valueOf(stmtVal).trim().isEmpty()) {
                StatementHdr s = mapper.mapToStatement(row, mappingRoot, sourceBank, file.getName());
                if (s == null) continue;
                if (s.getSourceBank() == null) s.setSourceBank(sourceBank);

                Optional<StatementHdr> existing = (s.getStatementId() != null) ?
                        hdrRepo.findByStatementIdAndSourceBank(s.getStatementId(), s.getSourceBank()) : Optional.empty();
                if (existing.isPresent()) {
                    StatementHdr ex = existing.get();
                    ex.setRawPayload(s.getRawPayload());
                    ex.setAccountName(s.getAccountName());
                    ex.setAccountNo(s.getAccountNo());
                    ex.setStartDate(s.getStartDate());
                    ex.setEndDate(s.getEndDate());
                    hdrRepo.save(ex);
                    statementsUpdated++;
                } else {
                    hdrRepo.save(s);
                    statementsInserted++;
                }
            } else {
                StatementDetail d = mapper.mapToDetail(row, mappingRoot, sourceBank);
                if (d == null) {
                    detailsSkipped++;
                    continue;
                }
                if (d.getSourceBank() == null || d.getSourceBank().isBlank()) d.setSourceBank(sourceBank);

                if (d.getDetailId() == null || d.getDetailId().isBlank()) {
                    d.setDetailId(java.util.UUID.randomUUID().toString());
                }
                if (d.getStatementId() == null || d.getStatementId().isBlank()) {
                    // fallback: try file-based statement id
                    d.setStatementId("UNKNOWN-" + file.getName());
                }

                // try to link parent if exists
                Optional<StatementHdr> parent = hdrRepo.findByStatementIdAndSourceBank(d.getStatementId(), d.getSourceBank());
                parent.ifPresent(d::setStatementRef);

                detailRepo.save(d);
                detailsInserted++;
            }
        }

        Map<String,Integer> result = new HashMap<>();
        result.put("statementsInserted", statementsInserted);
        result.put("statementsUpdated", statementsUpdated);
        result.put("detailsInserted", detailsInserted);
        result.put("detailsSkipped", detailsSkipped);
        result.put("totalRowsProcessed", rows.size());
        return result;
    }
}
