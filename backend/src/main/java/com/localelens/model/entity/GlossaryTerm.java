package com.localelens.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "glossary_terms")
public class GlossaryTerm {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "language_code", nullable = false, length = 16)
    private String languageCode;

    @Column(name = "source_term", nullable = false, length = 200)
    private String sourceTerm;

    @Column(name = "expected_translation", nullable = false, length = 300)
    private String expectedTranslation;

    public GlossaryTerm() {
    }

    public GlossaryTerm(Project project, String languageCode, String sourceTerm, String expectedTranslation) {
        this.project = project;
        this.languageCode = languageCode;
        this.sourceTerm = sourceTerm;
        this.expectedTranslation = expectedTranslation;
    }

    public Long getId() {
        return id;
    }

    public Project getProject() {
        return project;
    }

    public void setProject(Project project) {
        this.project = project;
    }

    public String getLanguageCode() {
        return languageCode;
    }

    public void setLanguageCode(String languageCode) {
        this.languageCode = languageCode;
    }

    public String getSourceTerm() {
        return sourceTerm;
    }

    public void setSourceTerm(String sourceTerm) {
        this.sourceTerm = sourceTerm;
    }

    public String getExpectedTranslation() {
        return expectedTranslation;
    }

    public void setExpectedTranslation(String expectedTranslation) {
        this.expectedTranslation = expectedTranslation;
    }
}