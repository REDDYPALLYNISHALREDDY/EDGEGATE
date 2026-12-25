export type RunStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED';
export type IssueSeverity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
export type TabId = 'dashboard' | 'connect' | 'issues' | 'tools';

export interface HealthStatus {
  status: string;
  mysql: string;
  mongodb: string;
}

export interface Project {
  id: number;
  name: string;
  baseUrl: string;
  createdAt: string;
}

export interface PageTarget {
  id: number;
  projectId: number;
  routePath: string;
  viewportWidth: number;
  viewportHeight: number;
}

export interface GlossaryTerm {
  id: number;
  projectId: number;
  languageCode: string;
  sourceTerm: string;
  expectedTranslation: string;
}

export interface TestRun {
  id: number;
  projectId: number;
  status: RunStatus;
  selectedLanguages: string[];
  pseudoLocale: boolean;
  startedAt: string;
  finishedAt: string | null;
  passRate: number | null;
  errorMessage: string | null;
}

export interface TestIssue {
  id: number;
  runId: number;
  pageUrl: string;
  languageCode: string;
  viewportLabel: string;
  elementSelector: string;
  sampleText: string;
  issueType: string;
  severity: IssueSeverity;
  details: string;
  screenshotId: string | null;
  status: string;
  createdAt: string;
}

export interface RunReport {
  run: TestRun;
  totalIssues: number;
  issuesBySeverity: Record<string, number>;
  issuesByLanguage: Record<string, number>;
  issuesByType: Record<string, number>;
  issues: TestIssue[];
}

export interface CiGateResponse {
  runId: number;
  runStatus: RunStatus;
  passed: boolean;
  criticalIssues: number;
  maxCriticalAllowed: number;
  reason: string;
}

export interface ScreenshotEvidence {
  id: string;
  runId: number;
  pageUrl: string;
  languageCode: string;
  viewportLabel: string;
  filePath: string;
  capturedAt: string;
}

export interface ReproductionTrace {
  id: string;
  runId: number;
  issueId: number;
  steps: string[];
  consoleErrors: string[];
  createdAt: string;
}

export interface ElementDelta {
  selector: string;
  baselineText: string;
  targetText: string;
  baselineWidth: number;
  targetWidth: number;
  widthDelta: number;
  baselineHeight: number;
  targetHeight: number;
  heightDelta: number;
  missingInTarget: boolean;
}

export interface PageLocaleDiff {
  pageUrl: string;
  viewportLabel: string;
  baselineLanguage: string;
  targetLanguage: string;
  baselineElementCount: number;
  targetElementCount: number;
  missingElements: number;
  shiftedElements: number;
  deltas: ElementDelta[];
}

export interface PseudoPreviewResponse {
  mappings: Record<string, string>;
  results: string[];
}

export interface DetectLanguageResponse {
  detectedLanguageCode: string;
  detectedLanguageName: string;
  confidence: number;
  scores: Record<string, number>;
}

export interface CountItem {
  label: string;
  count: number;
  pct: number;
}

export interface PseudoPair {
  original: string;
  pseudo: string;
}

export interface ScoreItem {
  code: string;
  score: number;
  pct: number;
}