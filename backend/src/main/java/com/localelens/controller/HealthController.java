package com.localelens.controller;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final DataSource dataSource;
    private final MongoTemplate mongoTemplate;

    public HealthController(DataSource dataSource, MongoTemplate mongoTemplate) {
        this.dataSource = dataSource;
        this.mongoTemplate = mongoTemplate;
    }

    @GetMapping
    public Map<String, Object> check() {
        boolean mysqlUp = false;
        boolean mongoUp = false;

        try (Connection conn = dataSource.getConnection()) {
            mysqlUp = conn.isValid(2);
        } catch (Exception ignored) {
        }

        try {
            Document res = mongoTemplate.getDb().runCommand(new Document("ping", 1));
            Number ok = res.get("ok", Number.class);
            mongoUp = ok != null && ok.intValue() == 1;
        } catch (Exception ignored) {
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", (mysqlUp && mongoUp) ? "UP" : "DEGRADED");
        body.put("mysql", mysqlUp ? "UP" : "DOWN");
        body.put("mongodb", mongoUp ? "UP" : "DOWN");
        return body;
    }
}