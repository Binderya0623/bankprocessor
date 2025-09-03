package com.mongolid.bankprocessor.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Loads JSON mapping files from classpath or filesystem and exposes lookup utilities.
 *
 * Default mapping path (classpath): "classpath:mappings" -> loads resources matching classpath*:mappings/*.json
 * To use external folder, set import.mappings-path=/opt/myapp/mappings (or file:/opt/myapp/mappings)
 */
@Component
public class MappingConfigLoader {

    private static final Logger logger = LoggerFactory.getLogger(MappingConfigLoader.class);

    private final ObjectMapper objectMapper;

    /**
     * Can be:
     * - classpath:mappings (default) — will search classpath*:mappings/*.json
     * - file system path like /opt/bank-processor/mappings
     * - file:/opt/bank-processor/mappings
     */
    @Value("${import.mappings-path:classpath:mappings}")
    private String mappingsPath;

    // Keep insertion order for deterministic selection
    private final List<JsonNode> mappingsList = Collections.synchronizedList(new ArrayList<>());

    // index by bankCode (if provided in mapping JSON)
    private final Map<String, JsonNode> mappingsByBankCode = new ConcurrentHashMap<>();

    public MappingConfigLoader(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        try {
            loadMappings();
        } catch (Exception e) {
            logger.error("Failed to load mapping files from '{}': {}", mappingsPath, e.getMessage(), e);
        }
    }

    /**
     * Load mappings from the configured path.
     * Clears any cached mappings first.
     */
    public synchronized void loadMappings() throws IOException {
        mappingsList.clear();
        mappingsByBankCode.clear();

        // If mappingsPath starts with "classpath" or is the default, load from classpath
        if (mappingsPath == null || mappingsPath.trim().isEmpty() || mappingsPath.startsWith("classpath")) {
            loadFromClasspath("classpath*:mappings/*.json");
        }

        // Also support filesystem directory path or file: URI
        if (mappingsPath != null && (mappingsPath.startsWith("file:") || new File(mappingsPath).exists())) {
            String fsPath = mappingsPath;
            if (mappingsPath.startsWith("file:")) {
                fsPath = mappingsPath.substring("file:".length());
            }
            loadFromFilesystem(fsPath);
        }

        // If user provided a special pattern (e.g. classpath:otherdir), attempt to load that too
        if (mappingsPath != null && mappingsPath.startsWith("classpath:") && !mappingsPath.equals("classpath:mappings")) {
            String pattern = mappingsPath.replace("classpath:", "classpath*:") + "/*.json";
            loadFromClasspath(pattern);
        }

        logger.info("Loaded {} mapping(s).", mappingsList.size());
    }

    private void loadFromClasspath(String resourcePattern) {
        try {
            logger.info("Loading mapping resources from classpath pattern '{}'", resourcePattern);
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources(resourcePattern);
            for (Resource r : resources) {
                try {
                    JsonNode node = objectMapper.readTree(r.getInputStream());
                    addMapping(node);
                    logger.debug("Loaded mapping from classpath resource: {}", r.getFilename());
                } catch (Exception e) {
                    logger.warn("Failed to parse mapping resource {}: {}", r.getFilename(), e.getMessage());
                }
            }
        } catch (IOException e) {
            logger.warn("No mapping resources found for pattern {}: {}", resourcePattern, e.getMessage());
        }
    }

    private void loadFromFilesystem(String folderPath) {
        File folder = new File(folderPath);
        if (!folder.exists() || !folder.isDirectory()) {
            logger.debug("Mappings folder '{}' does not exist or not a directory — skipping filesystem load.", folderPath);
            return;
        }
        logger.info("Loading mapping JSON files from filesystem folder '{}'", folderPath);
        File[] files = folder.listFiles((d, name) -> name.toLowerCase().endsWith(".json"));
        if (files == null) return;
        Arrays.stream(files).sorted().forEach(f -> {
            try {
                String content = new String(Files.readAllBytes(f.toPath()));
                JsonNode node = objectMapper.readTree(content);
                addMapping(node);
                logger.debug("Loaded mapping from filesystem file: {}", f.getName());
            } catch (Exception e) {
                logger.warn("Failed to parse mapping file {}: {}", f.getName(), e.getMessage());
            }
        });
    }

    private void addMapping(JsonNode node) {
        // Basic validation: node should be an object
        if (node == null || !node.isObject()) {
            logger.warn("Ignoring invalid mapping node (not an object)");
            return;
        }
        mappingsList.add(node);

        // If bankCode exists, index it
        JsonNode bankCodeNode = node.get("bankCode");
        if (bankCodeNode != null && bankCodeNode.isTextual()) {
            String bankCode = bankCodeNode.asText().trim();
            if (!bankCode.isEmpty()) {
                // later mappings with same bankCode will overwrite (you can change behavior)
                mappingsByBankCode.put(bankCode, node);
            }
        }
    }

    /**
     * Return all loaded mappings in insertion order.
     */
    public List<JsonNode> getAllMappings() {
        return Collections.unmodifiableList(mappingsList);
    }

    /**
     * Lookup mapping by bank code, if mapping JSON contains "bankCode" property.
     */
    public Optional<JsonNode> getMappingByBankCode(String bankCode) {
        if (bankCode == null) return Optional.empty();
        return Optional.ofNullable(mappingsByBankCode.get(bankCode));
    }

    /**
     * Attempt to find best mapping for a filename (and optional sheetName).
     * Logic:
     *  - If mapping has "filePatterns" array, treat each entry as a regex and match fileName.
     *  - If mapping has "sheetName" or "sheetTitle", you can extend to match sheetName as well.
     *  - Returns the first mapping that matches (preserves order of loaded files).
     */
    public Optional<JsonNode> findMappingForFile(String fileName, String sheetName) {
        if (fileName == null) return Optional.empty();

        // Normalize fileName
        String name = new File(fileName).getName();

        // First pass: explicit patterns
        for (JsonNode cfg : mappingsList) {
            JsonNode patterns = cfg.get("filePatterns");
            if (patterns != null && patterns.isArray()) {
                for (JsonNode p : patterns) {
                    if (!p.isTextual()) continue;
                    String patternText = p.asText().trim();
                    if (patternText.isEmpty()) continue;

                    try {
                        // Treat patternText as regex. If it doesn't compile, fallback to contains.
                        Pattern pattern = Pattern.compile(patternText);
                        if (pattern.matcher(name).find()) {
                            return Optional.of(cfg);
                        }
                    } catch (Exception rex) {
                        // fallback to simple substring matching (strip .* common pattern)
                        String plain = patternText.replace(".*", "");
                        if (!plain.isEmpty() && name.contains(plain)) {
                            return Optional.of(cfg);
                        }
                    }
                }
            }
        }

        // Second pass: try match by sheet name if mapping declares a name
        if (sheetName != null && !sheetName.trim().isEmpty()) {
            String sheet = sheetName.trim().toLowerCase();
            for (JsonNode cfg : mappingsList) {
                JsonNode sheetNode = cfg.get("sheetName");
                if (sheetNode != null && sheetNode.isTextual()) {
                    String s = sheetNode.asText().trim().toLowerCase();
                    if (!s.isEmpty() && sheet.contains(s)) {
                        return Optional.of(cfg);
                    }
                }
            }
        }

        // Third pass: fallback -> if there is exactly one mapping loaded, return it (convenience)
        if (mappingsList.size() == 1) {
            return Optional.of(mappingsList.get(0));
        }

        return Optional.empty();
    }

    /**
     * Force reload mappings from configured locations.
     */
    public synchronized void reload() {
        try {
            loadMappings();
        } catch (IOException e) {
            logger.error("Failed to reload mapping files: {}", e.getMessage(), e);
        }
    }

    /**
     * Utility to print mapping identification for logging/debugging.
     */
    public String describe(JsonNode mapping) {
        if (mapping == null) return "<null>";
        String bank = mapping.path("bankCode").asText("");
        String name = mapping.path("name").asText("");
        if (!bank.isEmpty()) return bank + (name.isEmpty() ? "" : " (" + name + ")");
        if (!name.isEmpty()) return name;
        return mapping.toString();
    }

}