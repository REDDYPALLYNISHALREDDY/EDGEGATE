package com.localelens.repository.mongo;

import com.localelens.model.document.ReproductionTrace;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ReproductionTraceRepository extends MongoRepository<ReproductionTrace, String> {
    List<ReproductionTrace> findByRunId(Long runId);
    List<ReproductionTrace> findByIssueId(Long issueId);
    void deleteByRunId(Long runId);
}