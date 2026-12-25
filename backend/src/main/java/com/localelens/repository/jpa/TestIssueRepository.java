package com.localelens.repository.jpa;

import com.localelens.model.entity.IssueSeverity;
import com.localelens.model.entity.TestIssue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TestIssueRepository extends JpaRepository<TestIssue, Long> {
    List<TestIssue> findByRunId(Long runId);
    List<TestIssue> findByRunIdAndLanguageCode(Long runId, String languageCode);
    List<TestIssue> findByRunIdAndSeverity(Long runId, IssueSeverity severity);
    List<TestIssue> findByRunIdAndLanguageCodeAndSeverity(Long runId, String languageCode, IssueSeverity severity);
    long countByRunIdAndSeverity(Long runId, IssueSeverity severity);
    void deleteByRunId(Long runId);
}