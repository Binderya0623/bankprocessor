package com.mongolid.bankprocessor.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongolid.bankprocessor.service.ExcelParserService;
import com.mongolid.bankprocessor.service.ImportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/upload")
public class UploadController {

    private final Logger logger = LoggerFactory.getLogger(UploadController.class);

    private final ImportService importService;
    private final ObjectMapper objectMapper;
    private final ExcelParserService excelParserService;
    private final com.mongolid.bankprocessor.config.MappingConfigLoader mappingConfigLoader;

    public UploadController(ImportService importService,
                            ObjectMapper objectMapper,
                            ExcelParserService excelParserService,
                            com.mongolid.bankprocessor.config.MappingConfigLoader mappingConfigLoader) {
        this.importService = importService;
        this.objectMapper = objectMapper;
        this.excelParserService = excelParserService;
        this.mappingConfigLoader = mappingConfigLoader;
    }

    /**
     * Upload with explicit bank type and optional mapping JSON file.
     *
     * Required parts:
     *  - file: Excel file (xlsx/xls)
     *  - bankType: String like BANK_A
     *
     * Optional part:
     *  - mapping: mapping JSON file (application/json). If present it will be used.
     *
     * Example:
     * curl -X POST "http://localhost:8080/api/upload/withBank" \
     *   -F "file=@/path/Statement_MNT_5564190560.xlsx" \
     *   -F "bankType=BANK_A" \
     *   -F "mapping=@/path/bank_a.mapping.json;type=application/json"
     */
    @PostMapping(path = "/withBank", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> uploadWithBankAndOptionalMapping(
            @RequestPart("file") MultipartFile file,
            @RequestPart("bankType") String bankType,
            @RequestPart(value = "mapping", required = false) MultipartFile mappingPart
    ) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Missing Excel file"));
        }
        if (bankType == null || bankType.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Missing bankType (e.g. BANK_A)"));
        }

        Path tempFilePath = null;
        Path tempMappingPath = null;
        try {
            // Save uploaded Excel to temp file
            tempFilePath = Files.createTempFile("uploaded-", "-" + file.getOriginalFilename());
            file.transferTo(tempFilePath.toFile());

            JsonNode mappingJson = null;

            if (mappingPart != null && !mappingPart.isEmpty()) {
                // mapping provided by user
                tempMappingPath = Files.createTempFile("mapping-", ".json");
                mappingPart.transferTo(tempMappingPath.toFile());
                String mappingContent = Files.readString(tempMappingPath);
                mappingJson = objectMapper.readTree(mappingContent);
                logger.info("Using user-supplied mapping (mapping file).");
            } else {
                // find mapping by bankType
                Optional<JsonNode> maybe = mappingConfigLoader.getMappingByBankCode(bankType);
                if (maybe.isPresent()) {
                    mappingJson = maybe.get();
                    logger.info("Using mapping from MappingConfigLoader for bankType={}", bankType);
                } else {
                    return ResponseEntity.badRequest().body(Map.of(
                            "error", "No mapping provided and no mapping found for bankType: " + bankType,
                            "hint", "Upload a mapping JSON with the multipart key 'mapping' or add a mapping file to mappings/ folder"
                    ));
                }
            }

            // Optionally ensure the mappingJson contains the bankCode - prefer explicit mapping value if present
            String mappingBankCode = mappingJson.path("bankCode").asText(null);
            if (mappingBankCode == null || mappingBankCode.isBlank()) {
                // inject provided bankType into mappingJson (so downstream sees it)
                ((com.fasterxml.jackson.databind.node.ObjectNode) mappingJson).put("bankCode", bankType);
            }

            // Preview rows (non-empty rows parsed)
            int sheetIndex = mappingJson.path("sheet").asInt(0);
            int headerRowIndex = mappingJson.path("headerRowIndex").asInt(-1);
            var previewRows = excelParserService.parseFile(tempFilePath.toFile(), sheetIndex, headerRowIndex);
            int previewCount = previewRows.size();

            // Call import service which now returns a summary map (counts)
            Map<String, Integer> stats = importService.processFileWithStats(tempFilePath.toFile(), mappingJson);

            Map<String, Object> resp = new HashMap<>();
            resp.put("status", "ok");
            resp.put("fileName", file.getOriginalFilename());
            resp.put("bankType", bankType);
            resp.put("mappingBankCode", mappingJson.path("bankCode").asText(null));
            resp.put("previewRows", previewCount);
            resp.put("importStats", stats);

            return ResponseEntity.ok(resp);

        } catch (Exception e) {
            logger.error("Upload/import failed: {}", e.getMessage(), e);
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        } finally {
            try { if (tempFilePath != null) Files.deleteIfExists(tempFilePath); } catch (Exception ignore) {}
            try { if (tempMappingPath != null) Files.deleteIfExists(tempMappingPath); } catch (Exception ignore) {}
        }
    }
}