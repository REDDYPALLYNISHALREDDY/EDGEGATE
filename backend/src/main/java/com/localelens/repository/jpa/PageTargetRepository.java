package com.localelens.repository.jpa;

import com.localelens.model.entity.PageTarget;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PageTargetRepository extends JpaRepository<PageTarget, Long> {
    List<PageTarget> findByProjectId(Long projectId);
    void deleteByProjectId(Long projectId);
}