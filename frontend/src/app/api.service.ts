import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CiGateResponse,
  DetectLanguageResponse,
  GlossaryTerm,
  HealthStatus,
  PageLocaleDiff,
  PageTarget,
  Project,
  PseudoPreviewResponse,
  ReproductionTrace,
  RunReport,
  ScreenshotEvidence,
  TestRun
} from './models';

@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = '/api/v1';

  getHealth(): Observable<HealthStatus> {
    return this.http.get<HealthStatus>(`${this.baseUrl}/health`);
  }

  listProjects(): Observable<Project[]> {
    return this.http.get<Project[]>(`${this.baseUrl}/projects`);
  }

  createProject(name: string, baseUrl: string): Observable<Project> {
    return this.http.post<Project>(`${this.baseUrl}/projects`, { name, baseUrl });
  }

  deleteProject(projectId: number): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/projects/${projectId}`);
  }

  listPages(projectId: number): Observable<PageTarget[]> {
    return this.http.get<PageTarget[]>(`${this.baseUrl}/projects/${projectId}/pages`);
  }

  addPage(
    projectId: number,
    routePath: string,
    viewportWidth: number,
    viewportHeight: number
  ): Observable<PageTarget> {
    return this.http.post<PageTarget>(`${this.baseUrl}/projects/${projectId}/pages`, {
      routePath,
      viewportWidth,
      viewportHeight
    });
  }

  listGlossary(projectId: number): Observable<GlossaryTerm[]> {
    return this.http.get<GlossaryTerm[]>(`${this.baseUrl}/projects/${projectId}/glossary`);
  }

  addGlossaryTerm(
    projectId: number,
    languageCode: string,
    sourceTerm: string,
    expectedTranslation: string
  ): Observable<GlossaryTerm> {
    return this.http.post<GlossaryTerm>(`${this.baseUrl}/projects/${projectId}/glossary`, {
      languageCode,
      sourceTerm,
      expectedTranslation
    });
  }

  listRuns(projectId?: number): Observable<TestRun[]> {
    let params = new HttpParams();
    if (projectId !== undefined) {
      params = params.set('projectId', String(projectId));
    }
    return this.http.get<TestRun[]>(`${this.baseUrl}/runs`, { params });
  }

  createRun(
    projectId: number,
    languages: string[],
    pseudoLocale: boolean,
    languageStorageKey?: string,
    loginEmail?: string,
    loginPassword?: string
  ): Observable<TestRun> {
    const body: Record<string, unknown> = { projectId, languages, pseudoLocale };
    if (languageStorageKey) body['languageStorageKey'] = languageStorageKey;
    if (loginEmail) body['loginEmail'] = loginEmail;
    if (loginPassword) body['loginPassword'] = loginPassword;
    return this.http.post<TestRun>(`${this.baseUrl}/runs`, body);
  }

  getRun(runId: number): Observable<TestRun> {
    return this.http.get<TestRun>(`${this.baseUrl}/runs/${runId}`);
  }

  getReport(runId: number): Observable<RunReport> {
    return this.http.get<RunReport>(`${this.baseUrl}/runs/${runId}/report`);
  }

  getScreenshots(runId: number): Observable<ScreenshotEvidence[]> {
    return this.http.get<ScreenshotEvidence[]>(`${this.baseUrl}/runs/${runId}/screenshots`);
  }

  getIssueTrace(runId: number, issueId: number): Observable<ReproductionTrace[]> {
    return this.http.get<ReproductionTrace[]>(
      `${this.baseUrl}/runs/${runId}/issues/${issueId}/trace`
    );
  }

  getDomDiff(runId: number): Observable<PageLocaleDiff[]> {
    return this.http.get<PageLocaleDiff[]>(`${this.baseUrl}/runs/${runId}/diff`);
  }

  getCiGate(runId: number, maxCritical: number): Observable<CiGateResponse> {
    const params = new HttpParams().set('maxCritical', String(maxCritical));
    return this.http.get<CiGateResponse>(`${this.baseUrl}/ci/runs/${runId}/gate`, { params });
  }

  screenshotUrl(screenshotId: string): string {
    return `${this.baseUrl}/screenshots/${screenshotId}`;
  }

  pseudoLocalize(texts: string[]): Observable<PseudoPreviewResponse> {
    return this.http.post<PseudoPreviewResponse>(`${this.baseUrl}/tools/pseudo-localize`, {
      texts
    });
  }

  detectLanguage(text: string): Observable<DetectLanguageResponse> {
    return this.http.post<DetectLanguageResponse>(`${this.baseUrl}/tools/detect-language`, {
      text
    });
  }
}