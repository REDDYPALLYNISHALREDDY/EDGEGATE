package com.localelens.repository.mongo;

import com.localelens.model.document.ScreenshotEvidence;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ScreenshotEvidenceRepository extends MongoRepository<ScreenshotEvidence, String> {
    List<ScreenshotEvidence> findByRunId(Long runId);
    void deleteByRunId(Long runId);
}