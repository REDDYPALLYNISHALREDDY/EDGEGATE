package com.localelens.repository.mongo;

import com.localelens.model.document.DomSnapshot;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface DomSnapshotRepository extends MongoRepository<DomSnapshot, String> {
    List<DomSnapshot> findByRunId(Long runId);
    void deleteByRunId(Long runId);
}