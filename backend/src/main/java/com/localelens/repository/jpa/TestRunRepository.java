package com.localelens.repository.jpa;

import com.localelens.model.entity.TestRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TestRunRepository extends JpaRepository<TestRun, Long> {
    List<TestRun> findByProjectIdOrderByStartedAtDesc(Long projectId);
    List<TestRun> findAllByOrderByStartedAtDesc();
    void deleteByProjectId(Long projectId);
}