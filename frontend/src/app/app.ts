import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from './api.service';
import {
  CiGateResponse,
  CountItem,
  DetectLanguageResponse,
  GlossaryTerm,
  HealthStatus,
  PageLocaleDiff,
  PageTarget,
  Project,
  PseudoPair,
  PseudoPreviewResponse,
  ReproductionTrace,
  RunReport,
  ScoreItem,
  ScreenshotEvidence,
  TabId,
  TestIssue,
  TestRun
} from './models';

type ThemeMode = 'light' | 'dark' | 'system';

const GAUGE_CIRCUMFERENCE = 326.73;

@Component({
  selector: 'app-root',
  imports: [FormsModule, DatePipe, DecimalPipe],
  templateUrl: './app.html',
  styleUrl: './app.css'
})
export class App implements OnInit, OnDestroy {
  private readonly api = inject(ApiService);
  private readonly themeStorageKey = 'localelens-theme';
  private pollTimerId: number | null = null;
  private refreshTimerId: number | null = null;
  private mediaQuery: MediaQueryList | null = null;
  private readonly systemThemeListener = (): void => {
    if (this.themeMode() === 'system') {
      this.applyTheme('system');
    }
  };

  readonly availableLanguages = [
    { code: 'en', label: 'English (en)' },
    { code: 'te', label: 'Telugu — తెలుగు (te)' },
    { code: 'hi', label: 'Hindi — हिन्दी (hi)' },
    { code: 'ta', label: 'Tamil — தமிழ் (ta)' }
  ];

  themeMode = signal<ThemeMode>('system');
  refreshing = signal<boolean>(false);

  activeTab = signal<TabId>('dashboard');
  errorMessage = signal<string>('');
  noticeMessage = signal<string>('');
  busy = signal<boolean>(false);
  copiedYaml = signal<boolean>(false);

  health = signal<HealthStatus | null>(null);
  projects = signal<Project[]>([]);
  selectedProjectId = signal<number | null>(null);
  pages = signal<PageTarget[]>([]);
  glossaryTerms = signal<GlossaryTerm[]>([]);
  runs = signal<TestRun[]>([]);
  selectedRun = signal<TestRun | null>(null);
  report = signal<RunReport | null>(null);
  screenshots = signal<ScreenshotEvidence[]>([]);
  domDiffs = signal<PageLocaleDiff[]>([]);
  ciGate = signal<CiGateResponse | null>(null);
  selectedIssue = signal<TestIssue | null>(null);
  selectedTraces = signal<ReproductionTrace[]>([]);
  traceLoading = signal<boolean>(false);

  newProjectName = signal<string>('');
  newProjectUrl = signal<string>('');
  newRoutePath = signal<string>('/');
  newViewportWidth = signal<number>(1280);
  newViewportHeight = signal<number>(720);
  newGlossaryLang = signal<string>('te');
  newGlossarySource = signal<string>('');
  newGlossaryExpected = signal<string>('');
  scanLanguages = signal<string[]>(['en', 'te', 'hi', 'ta']);
  scanPseudo = signal<boolean>(true);
  languageStorageKey = signal<string>('');
  loginEmail = signal<string>('');
  loginPassword = signal<string>('');
  maxCritical = signal<number>(0);

  filterLanguage = signal<string>('ALL');
  filterSeverity = signal<string>('ALL');
  filterType = signal<string>('ALL');
  filterSearch = signal<string>('');

  pseudoInput = signal<string>('');
  pseudoResult = signal<PseudoPreviewResponse | null>(null);
  detectInput = signal<string>('');
  detectResult = signal<DetectLanguageResponse | null>(null);

  selectedProject = computed(() => {
    const id = this.selectedProjectId();
    return this.projects().find((p) => p.id === id) ?? null;
  });

  currentPassRate = computed(() => {
    const rate = this.report()?.run.passRate ?? this.selectedRun()?.passRate ?? 0;
    return Math.max(0, Math.min(100, rate));
  });

  gaugeDashOffset = computed(() => {
    const ratio = this.currentPassRate() / 100;
    return GAUGE_CIRCUMFERENCE * (1 - ratio);
  });

  severityBars = computed(() => this.toCountItems(this.report()?.issuesBySeverity));
  languageBars = computed(() => this.toCountItems(this.report()?.issuesByLanguage));
  typeBars = computed(() => this.toCountItems(this.report()?.issuesByType));

  availableIssueTypes = computed(() => {
    const set = new Set<string>();
    for (const issue of this.report()?.issues ?? []) {
      set.add(issue.issueType);
    }
    return Array.from(set).sort();
  });

  filteredIssues = computed(() => {
    const lang = this.filterLanguage();
    const sev = this.filterSeverity();
    const type = this.filterType();
    const query = this.filterSearch().trim().toLowerCase();

    return (this.report()?.issues ?? []).filter((issue) => {
      if (lang !== 'ALL' && issue.languageCode !== lang) return false;
      if (sev !== 'ALL' && issue.severity !== sev) return false;
      if (type !== 'ALL' && issue.issueType !== type) return false;
      if (query) {
        const hay = [
          issue.elementSelector,
          issue.sampleText,
          issue.details,
          issue.issueType,
          issue.viewportLabel
        ]
          .join(' ')
          .toLowerCase();
        if (!hay.includes(query)) return false;
      }
      return true;
    });
  });

  baselineScreenshot = computed(() => {
    const issue = this.selectedIssue();
    if (!issue) return null;
    const targetUrl = this.normalizeUrl(issue.pageUrl);
    return (
      this.screenshots().find(
        (s) =>
          s.languageCode.toLowerCase() === 'en' &&
          s.viewportLabel === issue.viewportLabel &&
          this.normalizeUrl(s.pageUrl) === targetUrl
      ) ?? null
    );
  });

  pseudoPairs = computed(() => {
    const res = this.pseudoResult();
    if (!res) return [] as PseudoPair[];
    return Object.entries(res.mappings).map(([original, pseudo]) => ({ original, pseudo }));
  });

  detectScores = computed(() => {
    const res = this.detectResult();
    if (!res) return [] as ScoreItem[];
    return Object.entries(res.scores)
      .map(([code, score]) => ({
        code,
        score,
        pct: Math.round(score * 1000) / 10
      }))
      .sort((a, b) => b.score - a.score);
  });

  ciWorkflowYaml = computed(() => {
    const projectId = this.selectedProjectId() ?? 1;
    const limit = this.maxCritical();
    return [
      'name: LocaleLens Quality Gate',
      'on:',
      '  pull_request:',
      '  push:',
      '    branches: [main]',
      '',
      'jobs:',
      '  localization-check:',
      '    runs-on: ubuntu-latest',
      '    steps:',
      '      - name: Trigger LocaleLens Scan',
      '        env:',
      '          LOCALELENS_URL: ${{ vars.LOCALELENS_URL }}',
      '        run: |',
      `          RUN_ID=$(curl -sf -X POST "$LOCALELENS_URL/api/v1/runs" \\`,
      '            -H "Content-Type: application/json" \\',
      `            -d '{"projectId": ${projectId}, "languages": ["en","te","hi","ta"], "pseudoLocale": true}' \\`,
      '            | jq -r ".id")',
      '          for i in $(seq 1 30); do',
      '            STATUS=$(curl -sf "$LOCALELENS_URL/api/v1/runs/$RUN_ID" | jq -r ".status")',
      '            if [ "$STATUS" = "COMPLETED" ] || [ "$STATUS" = "FAILED" ]; then break; fi',
      '            sleep 5',
      '          done',
      `          GATE=$(curl -sf "$LOCALELENS_URL/api/v1/ci/runs/$RUN_ID/gate?maxCritical=${limit}")`,
      '          echo "$GATE"',
      '          PASSED=$(echo "$GATE" | jq -r ".passed")',
      '          if [ "$PASSED" != "true" ]; then exit 1; fi'
    ].join('\n');
  });

  constructor() {
    this.initTheme();
  }

  ngOnInit(): void {
    this.refreshHealth();
    this.loadProjects();
  }

  ngOnDestroy(): void {
    this.stopPolling();
    if (this.refreshTimerId !== null) {
      window.clearTimeout(this.refreshTimerId);
      this.refreshTimerId = null;
    }
    this.mediaQuery?.removeEventListener('change', this.systemThemeListener);
  }

  setTheme(mode: ThemeMode): void {
    this.themeMode.set(mode);
    try {
      window.localStorage.setItem(this.themeStorageKey, mode);
    } catch {
    }
    this.applyTheme(mode);
  }

  clearMessages(): void {
    this.errorMessage.set('');
    this.noticeMessage.set('');
  }

  refreshHealth(): void {
    if (this.refreshing()) return;
    this.refreshing.set(true);
    const startedAt = Date.now();
    const finishRefresh = (): void => {
      const remaining = Math.max(0, 500 - (Date.now() - startedAt));
      if (this.refreshTimerId !== null) {
        window.clearTimeout(this.refreshTimerId);
      }
      this.refreshTimerId = window.setTimeout(() => {
        this.refreshing.set(false);
        this.refreshTimerId = null;
      }, remaining);
    };

    this.api.getHealth().subscribe({
      next: (status) => {
        this.health.set(status);
        if (this.errorMessage().startsWith('Could not reach backend health endpoint')) {
          this.errorMessage.set('');
        }
        finishRefresh();
      },
      error: (err) => {
        this.health.set(null);
        this.handleError('Could not reach backend health endpoint', err);
        finishRefresh();
      }
    });
  }

  loadProjects(): void {
    this.api.listProjects().subscribe({
      next: (items) => {
        this.projects.set(items);
        if (items.length === 0) {
          this.selectedProjectId.set(null);
          this.pages.set([]);
          this.glossaryTerms.set([]);
          this.loadRuns(undefined);
          return;
        }
        const currentId = this.selectedProjectId();
        const exists = items.some((p) => p.id === currentId);
        const activeId = exists && currentId !== null ? currentId : items[0].id;
        this.selectProject(activeId);
      },
      error: (err) => this.handleError('Failed to load projects', err)
    });
  }

  selectProject(projectId: number): void {
    if (!Number.isFinite(projectId)) return;
    this.selectedProjectId.set(projectId);
    this.api.listPages(projectId).subscribe({
      next: (items) => this.pages.set(items),
      error: () => this.pages.set([])
    });
    this.api.listGlossary(projectId).subscribe({
      next: (items) => this.glossaryTerms.set(items),
      error: () => this.glossaryTerms.set([])
    });
    this.loadRuns(projectId);
  }

  createProject(): void {
    const name = this.newProjectName().trim();
    const url = this.newProjectUrl().trim();
    if (!name || !url) {
      this.errorMessage.set('Enter both project name and base URL.');
      return;
    }
    this.clearMessages();
    this.busy.set(true);
    this.api.createProject(name, url).subscribe({
      next: (created) => {
        this.busy.set(false);
        this.newProjectName.set('');
        this.newProjectUrl.set('');
        this.projects.update((list) => [...list, created]);
        this.selectProject(created.id);
        this.noticeMessage.set(`Created project "${created.name}" (#${created.id}).`);
      },
      error: (err) => {
        this.busy.set(false);
        this.handleError('Failed to create project', err);
      }
    });
  }

  deleteSelectedProject(): void {
    const project = this.selectedProject();
    if (!project) return;
    if (!window.confirm(`Delete "${project.name}" and all its runs?`)) return;

    this.clearMessages();
    this.stopPolling();
    this.api.deleteProject(project.id).subscribe({
      next: () => {
        this.noticeMessage.set(`Deleted project "${project.name}".`);
        this.selectedRun.set(null);
        this.report.set(null);
        this.screenshots.set([]);
        this.domDiffs.set([]);
        this.ciGate.set(null);
        this.selectedIssue.set(null);
        this.selectedTraces.set([]);
        this.loadProjects();
      },
      error: (err) => this.handleError('Failed to delete project', err)
    });
  }

  addPageTarget(): void {
    const projectId = this.selectedProjectId();
    if (projectId === null) {
      this.errorMessage.set('Create or select a project first.');
      return;
    }
    this.clearMessages();
    this.api
      .addPage(
        projectId,
        this.newRoutePath().trim() || '/',
        this.newViewportWidth(),
        this.newViewportHeight()
      )
      .subscribe({
        next: (saved) => {
          this.pages.update((list) => [...list, saved]);
          this.noticeMessage.set(
            `Added route ${saved.routePath} (${saved.viewportWidth}x${saved.viewportHeight}).`
          );
        },
        error: (err) => this.handleError('Failed to add page route', err)
      });
  }

  addGlossaryRule(): void {
    const projectId = this.selectedProjectId();
    if (projectId === null) {
      this.errorMessage.set('Create or select a project first.');
      return;
    }
    const source = this.newGlossarySource().trim();
    const expected = this.newGlossaryExpected().trim();
    if (!source || !expected) {
      this.errorMessage.set('Enter both source term and expected translation.');
      return;
    }
    this.clearMessages();
    this.api
      .addGlossaryTerm(projectId, this.newGlossaryLang(), source, expected)
      .subscribe({
        next: (saved) => {
          this.glossaryTerms.update((list) => [...list, saved]);
          this.noticeMessage.set(
            `Added glossary rule for ${saved.languageCode}: "${saved.sourceTerm}" -> "${saved.expectedTranslation}".`
          );
        },
        error: (err) => this.handleError('Failed to add glossary term', err)
      });
  }

  isLanguageChecked(code: string): boolean {
    return this.scanLanguages().includes(code);
  }

  toggleLanguage(code: string): void {
    this.scanLanguages.update((current) => {
      if (current.includes(code)) {
        return current.filter((c) => c !== code);
      }
      return [...current, code];
    });
  }

  startScan(): void {
    const projectId = this.selectedProjectId();
    if (projectId === null) {
      this.errorMessage.set('Create or select a project before launching a scan.');
      return;
    }
    const langs = this.scanLanguages();
    if (langs.length === 0 && !this.scanPseudo()) {
      this.errorMessage.set('Select at least one language or enable Pseudo-Locale.');
      return;
    }
    const email = this.loginEmail().trim();
    const password = this.loginPassword();
    if ((email && !password) || (!email && password)) {
      this.errorMessage.set('Enter both login email and password, or leave both blank.');
      return;
    }

    const storageKey = this.languageStorageKey().trim();

    this.clearMessages();
    this.busy.set(true);
    this.api
      .createRun(
        projectId,
        langs,
        this.scanPseudo(),
        storageKey || undefined,
        email || undefined,
        password || undefined
      )
      .subscribe({
        next: (run) => {
          this.busy.set(false);
          this.runs.update((list) => [run, ...list.filter((r) => r.id !== run.id)]);
          this.selectedRun.set(run);
          this.report.set(null);
          this.screenshots.set([]);
          this.domDiffs.set([]);
          this.ciGate.set(null);
          this.selectedIssue.set(null);
          this.selectedTraces.set([]);
          this.noticeMessage.set(`Scan #${run.id} queued. Running Playwright checks...`);
          this.activeTab.set('dashboard');
          this.startPolling(run.id);
        },
        error: (err) => {
          this.busy.set(false);
          this.handleError('Failed to start scan', err);
        }
      });
  }

  loadRuns(projectId: number | undefined): void {
    this.api.listRuns(projectId).subscribe({
      next: (items) => {
        this.runs.set(items);
        if (items.length === 0) {
          this.stopPolling();
          this.selectedRun.set(null);
          this.report.set(null);
          this.screenshots.set([]);
          this.domDiffs.set([]);
          this.ciGate.set(null);
          this.selectedIssue.set(null);
          this.selectedTraces.set([]);
          return;
        }
        const currentRunId = this.selectedRun()?.id;
        const target = items.find((r) => r.id === currentRunId) ?? items[0];
        this.openRun(target.id);
      },
      error: (err) => this.handleError('Failed to load runs', err)
    });
  }

  openRun(runId: number): void {
    this.stopPolling();
    this.selectedIssue.set(null);
    this.selectedTraces.set([]);
    this.api.getRun(runId).subscribe({
      next: (run) => {
        this.selectedRun.set(run);
        this.loadRunDetails(runId);
        if (run.status === 'QUEUED' || run.status === 'RUNNING') {
          this.startPolling(runId);
        }
      },
      error: (err) => this.handleError(`Failed to load run #${runId}`, err)
    });
  }

  loadRunDetails(runId: number): void {
    this.api.getReport(runId).subscribe({
      next: (rep) => {
        this.report.set(rep);
        if (!this.selectedIssue() && rep.issues.length > 0) {
          this.inspectIssue(rep.issues[0]);
        }
      },
      error: () => this.report.set(null)
    });
    this.api.getScreenshots(runId).subscribe({
      next: (shots) => this.screenshots.set(shots),
      error: () => this.screenshots.set([])
    });
    this.api.getDomDiff(runId).subscribe({
      next: (diffs) => this.domDiffs.set(diffs),
      error: () => this.domDiffs.set([])
    });
    this.evaluateCiGate(runId);
  }

  evaluateCiGate(runId?: number): void {
    const id = runId ?? this.selectedRun()?.id;
    if (!id) return;
    this.api.getCiGate(id, this.maxCritical()).subscribe({
      next: (gate) => this.ciGate.set(gate),
      error: () => this.ciGate.set(null)
    });
  }

  inspectIssue(issue: TestIssue): void {
    this.selectedIssue.set(issue);
    this.traceLoading.set(true);
    this.api.getIssueTrace(issue.runId, issue.id).subscribe({
      next: (traces) => {
        this.selectedTraces.set(traces);
        this.traceLoading.set(false);
      },
      error: () => {
        this.selectedTraces.set([]);
        this.traceLoading.set(false);
      }
    });
  }

  openIssueInCompare(issue: TestIssue): void {
    this.inspectIssue(issue);
    this.activeTab.set('issues');
  }

  screenshotSrc(screenshotId: string | null): string {
    return screenshotId ? this.api.screenshotUrl(screenshotId) : '';
  }

  downloadReportJson(): void {
    const rep = this.report();
    if (!rep) return;
    const blob = new Blob([JSON.stringify(rep, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `localelens-run-${rep.run.id}-report.json`;
    link.click();
    URL.revokeObjectURL(url);
  }

  copyWorkflowYaml(): void {
    navigator.clipboard.writeText(this.ciWorkflowYaml()).then(() => {
      this.copiedYaml.set(true);
      window.setTimeout(() => this.copiedYaml.set(false), 2000);
    });
  }

  runPseudoTool(): void {
    const lines = this.pseudoInput()
      .split('\n')
      .map((l) => l.trim())
      .filter((l) => l.length > 0);
    if (lines.length === 0) return;

    this.clearMessages();
    this.api.pseudoLocalize(lines).subscribe({
      next: (res) => this.pseudoResult.set(res),
      error: (err) => this.handleError('Pseudo-localization preview failed', err)
    });
  }

  runDetectTool(): void {
    const text = this.detectInput().trim();
    if (!text) return;

    this.clearMessages();
    this.api.detectLanguage(text).subscribe({
      next: (res) => this.detectResult.set(res),
      error: (err) => this.handleError('Language detection failed', err)
    });
  }

  onViewportWidthChange(value: string | number): void {
    const n = Number(value);
    this.newViewportWidth.set(Number.isFinite(n) && n > 0 ? n : 1280);
  }

  onViewportHeightChange(value: string | number): void {
    const n = Number(value);
    this.newViewportHeight.set(Number.isFinite(n) && n > 0 ? n : 720);
  }

  onMaxCriticalChange(value: string | number): void {
    const n = Number(value);
    this.maxCritical.set(Number.isFinite(n) && n >= 0 ? Math.floor(n) : 0);
    this.evaluateCiGate();
  }

  resetFilters(): void {
    this.filterLanguage.set('ALL');
    this.filterSeverity.set('ALL');
    this.filterType.set('ALL');
    this.filterSearch.set('');
  }

  private initTheme(): void {
    let saved: ThemeMode = 'system';
    try {
      const raw = window.localStorage.getItem(this.themeStorageKey);
      if (raw === 'light' || raw === 'dark' || raw === 'system') {
        saved = raw;
      }
    } catch {
      saved = 'system';
    }
    this.themeMode.set(saved);
    this.applyTheme(saved);
    this.mediaQuery = window.matchMedia('(prefers-color-scheme: dark)');
    this.mediaQuery.addEventListener('change', this.systemThemeListener);
  }

  private applyTheme(mode: ThemeMode): void {
    const resolved =
      mode === 'system'
        ? window.matchMedia('(prefers-color-scheme: dark)').matches
          ? 'dark'
          : 'light'
        : mode;
    document.documentElement.setAttribute('data-theme', resolved);
  }

  private startPolling(runId: number): void {
    this.stopPolling();
    this.pollTimerId = window.setInterval(() => {
      this.api.getRun(runId).subscribe({
        next: (run) => {
          this.selectedRun.set(run);
          this.runs.update((list) => list.map((r) => (r.id === run.id ? run : r)));
          if (run.status === 'COMPLETED' || run.status === 'FAILED') {
            this.stopPolling();
            this.loadRunDetails(run.id);
            if (run.status === 'COMPLETED') {
              this.noticeMessage.set(
                `Scan #${run.id} completed — pass rate ${run.passRate ?? 0}%.`
              );
            } else {
              this.errorMessage.set(`Scan #${run.id} failed: ${run.errorMessage ?? 'Unknown error'}`);
            }
          }
        },
        error: () => this.stopPolling()
      });
    }, 2500);
  }

  private stopPolling(): void {
    if (this.pollTimerId !== null) {
      window.clearInterval(this.pollTimerId);
      this.pollTimerId = null;
    }
  }

  private toCountItems(map: Record<string, number> | undefined): CountItem[] {
    if (!map) return [];
    const entries = Object.entries(map).sort((a, b) => b[1] - a[1]);
    const maxVal = entries.reduce((acc, item) => Math.max(acc, item[1]), 1);
    return entries.map(([label, count]) => ({
      label,
      count,
      pct: Math.round((count / maxVal) * 100)
    }));
  }

  private normalizeUrl(rawUrl: string): string {
    const qIndex = rawUrl.indexOf('?');
    if (qIndex < 0) return rawUrl;
    const base = rawUrl.slice(0, qIndex);
    const kept = rawUrl
      .slice(qIndex + 1)
      .split('&')
      .filter((part) => part && !part.toLowerCase().startsWith('lang='));
    return kept.length === 0 ? base : `${base}?${kept.join('&')}`;
  }

  private handleError(context: string, err: unknown): void {
    let detail = 'Unexpected error';
    if (err instanceof HttpErrorResponse) {
      if (typeof err.error === 'string' && err.error.trim()) {
        detail = err.error;
      } else if (err.error && typeof err.error === 'object' && 'message' in err.error) {
        detail = String(err.error.message);
      } else {
        detail = err.message;
      }
    }
    this.errorMessage.set(`${context}: ${detail}`);
  }
}