package com.mongolid.bankprocessor.runner;

import com.fasterxml.jackson.databind.JsonNode;
import com.mongolid.bankprocessor.service.ImportService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.List;
import java.util.Optional;

@Component
public class ImportRunner implements CommandLineRunner {

    private final ImportService importService;

    @Value("${import.folder:./incoming-excels}")
    private String importFolder;

    public ImportRunner(ImportService importService) {
        this.importService = importService;
    }

    @Override
    public void run(String... args) throws Exception {
        File folder = new File(importFolder);
        if (!folder.exists() || !folder.isDirectory()) {
            System.out.println("Import folder not found: " + folder.getAbsolutePath());
            return;
        }

        List<JsonNode> mappings = importService.loadMappings();

        for (File f : folder.listFiles((d, name) -> name.endsWith(".xlsx") || name.endsWith(".xls"))) {
            System.out.println("Processing file: " + f.getName());
            boolean matched = false;
            for (JsonNode cfg : mappings) {
                JsonNode patterns = cfg.path("filePatterns");
                if (patterns.isArray()) {
                    for (JsonNode p : patterns) {
                        String pattern = p.asText();
                        if (f.getName().matches(pattern) || f.getName().contains(pattern.replace(".*",""))) {
                            importService.processFile(f, cfg);
                            matched = true;
                            break;
                        }
                    }
                }
                if (!matched) {
                    // fallback: try sheet name match (optional)
                    // left out for brevity
                }
                if (matched) break;
            }
            if (!matched) {
                System.out.println("No mapping found for " + f.getName() + ". Skipping; add a mapping JSON.");
            }
        }

        System.out.println("Import finished.");
    }
}