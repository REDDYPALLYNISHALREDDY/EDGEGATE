package com.localelens.repository.jpa;

import com.localelens.model.entity.GlossaryTerm;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GlossaryTermRepository extends JpaRepository<GlossaryTerm, Long> {
    List<GlossaryTerm> findByProjectId(Long projectId);
    List<GlossaryTerm> findByProjectIdAndLanguageCode(Long projectId, String languageCode);
    void deleteByProjectId(Long projectId);
}